package grpc

import (
	"context"
	"fmt"
	"io"
	"log"
	"os"
	"sync"
	"sync/atomic"
	"time"

	pb "github.com/container-audit/ebpf-probe/pb"
	"github.com/container-audit/ebpf-probe/pkg/blocker"
	"google.golang.org/grpc"
	"google.golang.org/grpc/credentials/insecure"
	"google.golang.org/grpc/keepalive"
)

type Client struct {
	conn         *grpc.ClientConn
	client       pb.ConnectionAuditServiceClient
	eventChan    chan *pb.ConnectionRequest
	batchSize    int
	flushInterval time.Duration
	blocker      *blocker.Blocker
	probeID      string

	backpressureMu  sync.Mutex
	currentRate     int32
	minRate         int32
	overloadSignal  atomic.Bool
	droppedCount    atomic.Int64
	sentCount       atomic.Int64
}

func getProbeID() string {
	hostname, err := os.Hostname()
	if err != nil {
		return fmt.Sprintf("probe-%d", time.Now().Unix())
	}
	return hostname
}

func NewClient(serverAddr string, block *blocker.Blocker) (*Client, error) {
	conn, err := grpc.Dial(
		serverAddr,
		grpc.WithTransportCredentials(insecure.NewCredentials()),
		grpc.WithKeepaliveParams(keepalive.ClientParameters{
			Time:                10 * time.Second,
			Timeout:             3 * time.Second,
			PermitWithoutStream: true,
		}),
		grpc.WithInitialWindowSize(1<<15),
		grpc.WithInitialConnWindowSize(1<<15),
	)
	if err != nil {
		return nil, fmt.Errorf("failed to dial: %v", err)
	}

	client := pb.NewConnectionAuditServiceClient(conn)

	c := &Client{
		conn:          conn,
		client:        client,
		eventChan:     make(chan *pb.ConnectionRequest, 5000),
		batchSize:     100,
		flushInterval: 200 * time.Millisecond,
		blocker:       block,
		probeID:       getProbeID(),
		currentRate:   10000,
		minRate:       1000,
	}

	go c.batchLoop()
	go c.streamLoop()
	go c.backpressureMonitor()
	return c, nil
}

func (c *Client) streamLoop() {
	for {
		stream, err := c.client.StreamConnections(context.Background())
		if err != nil {
			log.Printf("Failed to create stream: %v, retrying...", err)
			time.Sleep(5 * time.Second)
			continue
		}

		log.Println("Bidirectional gRPC stream established")

		go func() {
			for {
				resp, err := stream.Recv()
				if err == io.EOF {
					log.Println("Stream closed by server")
					return
				}
				if err != nil {
					log.Printf("Stream recv error: %v", err)
					return
				}

				c.handleResponse(resp)
			}
		}()

		for req := range c.eventChan {
			if err := stream.Send(req); err != nil {
				log.Printf("Failed to send: %v", err)
				break
			}
		}

		stream.CloseSend()
	}
}

func (c *Client) handleResponse(resp *pb.ConnectionResponse) {
	if resp.Overload {
		c.overloadSignal.Store(true)
		newRate := resp.SuggestedRate
		if newRate > 0 {
			atomic.StoreInt32(&c.currentRate, newRate)
		}
	} else if c.overloadSignal.Load() {
		c.overloadSignal.Store(false)
		atomic.StoreInt32(&c.currentRate, 10000)
	}

	if resp.Block != nil && resp.Block.InstructionId != "" {
		log.Printf("[Blocker] Received instruction from server: %+v", resp.Block)
		go func(inst *pb.BlockInstruction) {
			success, msg := c.blocker.HandleInstruction(inst)
			log.Printf("[Blocker] Instruction result: success=%v, msg=%s", success, msg)
		}(resp.Block)
	}
}

func (c *Client) batchLoop() {
	batch := make([]*pb.ConnectionRequest, 0, c.batchSize)
	timer := time.NewTimer(c.flushInterval)
	defer timer.Stop()

	flush := func() {
		if len(batch) == 0 {
			return
		}
		c.sendBatch(batch)
		batch = batch[:0]
	}

	for {
		select {
		case req, ok := <-c.eventChan:
			if !ok {
				flush()
				return
			}
			req.ProbeId = c.probeID
			batch = append(batch, req)
			if len(batch) >= c.batchSize {
				flush()
				timer.Reset(c.flushInterval)
			}
		case <-timer.C:
			flush()
			timer.Reset(c.flushInterval)
		}
	}
}

func (c *Client) sendBatch(batch []*pb.ConnectionRequest) {
	if c.overloadSignal.Load() {
		rate := atomic.LoadInt32(&c.currentRate)
		if int32(len(batch)) > rate/10 {
			dropCount := len(batch) - int(rate/10)
			c.droppedCount.Add(int64(dropCount))
			batch = batch[:rate/10]
			if len(batch) == 0 {
				return
			}
		}
	}

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()

	resp, err := c.client.BatchReport(ctx, &pb.BatchConnectionRequest{Connections: batch})
	if err != nil {
		log.Printf("Batch report failed: %v, dropping %d events", err, len(batch))
		c.droppedCount.Add(int64(len(batch)))
		return
	}

	c.sentCount.Add(int64(len(batch)))

	if resp.Overload {
		c.overloadSignal.Store(true)
		newRate := resp.SuggestedRate
		if newRate > 0 {
			atomic.StoreInt32(&c.currentRate, newRate)
		}
	} else if c.overloadSignal.Load() {
		c.overloadSignal.Store(false)
		atomic.StoreInt32(&c.currentRate, 10000)
	}

	for _, block := range resp.Blocks {
		go func(inst *pb.BlockInstruction) {
			success, msg := c.blocker.HandleInstruction(inst)
			log.Printf("[Blocker] Batch instruction result: success=%v, msg=%s", success, msg)
		}(block)
	}
}

func (c *Client) backpressureMonitor() {
	ticker := time.NewTicker(10 * time.Second)
	defer ticker.Stop()

	for range ticker.C {
		dropped := c.droppedCount.Swap(0)
		sent := c.sentCount.Swap(0)
		if dropped > 0 || c.overloadSignal.Load() {
			log.Printf("[Backpressure] sent=%d dropped=%d rate=%d/s overload=%v",
				sent, dropped, atomic.LoadInt32(&c.currentRate), c.overloadSignal.Load())
		}
	}
}

func (c *Client) Send(req *pb.ConnectionRequest) {
	select {
	case c.eventChan <- req:
	default:
		c.droppedCount.Add(1)
	}
}

func (c *Client) Report(ctx context.Context, req *pb.ConnectionRequest) (*pb.ConnectionResponse, error) {
	req.ProbeId = c.probeID
	return c.client.ReportConnection(ctx, req)
}

func (c *Client) Close() {
	close(c.eventChan)
	c.conn.Close()
}
