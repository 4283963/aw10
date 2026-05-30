package main

import (
	"flag"
	"fmt"
	"log"
	"net"
	"os"
	"os/signal"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/container-audit/ebpf-probe/pkg/container"
	"github.com/container-audit/ebpf-probe/pkg/ebpf"
	grpcclient "github.com/container-audit/ebpf-probe/pkg/grpc"
	"github.com/container-audit/ebpf-probe/pkg/blocker"
	pb "github.com/container-audit/ebpf-probe/pb"
)

var (
	serverAddr   = flag.String("server", "localhost:50051", "gRPC server address")
	iface        = flag.String("iface", "any", "Network interface")
	sampleRate   = flag.Int("sample-rate", 1, "Sample every N-th event (1=全部, 10=每10个采1个)")
	maxEventsSec = flag.Int("max-events-sec", 20000, "每秒最大上报事件数")
)

func main() {
	flag.Parse()

	log.Println("Starting Container Network Audit Probe...")

	probe, err := ebpf.NewProbe()
	if err != nil {
		log.Fatalf("Failed to create eBPF probe: %v", err)
	}
	defer probe.Close()
	log.Println("eBPF probe attached successfully")

	resolver, err := container.NewResolver()
	if err != nil {
		log.Fatalf("Failed to create container resolver: %v", err)
	}
	defer resolver.Close()
	log.Println("Container resolver initialized")

	block := blocker.NewBlocker()
	log.Println("Traffic blocker initialized")

	client, err := grpcclient.NewClient(*serverAddr, block)
	if err != nil {
		log.Fatalf("Failed to create gRPC client: %v", err)
	}
	defer client.Close()
	log.Printf("gRPC client connected to %s", *serverAddr)

	var eventCount atomic.Int64
	var sampleCounter atomic.Int64
	var lastSecond atomic.Int64

	go func() {
		ticker := time.NewTicker(5 * time.Second)
		defer ticker.Stop()
		for range ticker.C {
			count := eventCount.Swap(0)
			log.Printf("[Stats] events/5s=%d avg=%.0f/s", count, float64(count)/5)
		}
	}()

	sig := make(chan os.Signal, 1)
	signal.Notify(sig, syscall.SIGINT, syscall.SIGTERM)

	go func() {
		log.Println("Listening for connect events...")
		for {
			event, err := probe.Read()
			if err != nil {
				log.Printf("Error reading event: %v", err)
				continue
			}

			if *sampleRate > 1 {
				n := sampleCounter.Add(1)
				if int(n)%*sampleRate != 0 {
					continue
				}
			}

			now := time.Now().Unix()
			prev := lastSecond.Load()
			if now != prev {
				if !lastSecond.CompareAndSwap(prev, now) {
					continue
				}
				eventCount.Store(1)
			} else {
				current := eventCount.Add(1)
				if int(current) > *maxEventsSec {
					continue
				}
			}

			containerInfo := resolver.Resolve(event.CgroupID, int(event.Pid))
			if containerInfo == nil {
				continue
			}

			srcIP := getSourceIP(event.Pid)

			req := &pb.ConnectionRequest{
				ContainerId:   containerInfo.ID,
				ContainerName: containerInfo.Name,
				SrcIp:         srcIP,
				SrcPort:       0,
				DestIp:        event.DAddr,
				DestPort:      uint32(event.DPort),
				Timestamp:     uint64(event.Timestamp.UnixNano()),
				Protocol:      "TCP",
				Pid:           event.Pid,
				Comm:          event.Comm,
			}

			client.Send(req)
		}
	}()

	<-sig
	log.Println("Shutting down...")
}

func getSourceIP(pid uint32) string {
	content, err := os.ReadFile(fmt.Sprintf("/proc/%d/net/tcp", pid))
	if err != nil {
		return "127.0.0.1"
	}

	if len(content) > 0 {
		lines := string(content)
		if len(lines) > 0 {
			_ = lines
		}
	}

	addrs, err := net.InterfaceAddrs()
	if err != nil {
		return "127.0.0.1"
	}

	for _, addr := range addrs {
		if ipNet, ok := addr.(*net.IPNet); ok && !ipNet.IP.IsLoopback() {
			if ipNet.IP.To4() != nil {
				return ipNet.IP.String()
			}
		}
	}

	return "127.0.0.1"
}
