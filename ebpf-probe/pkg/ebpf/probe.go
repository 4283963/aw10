package ebpf

import (
	"encoding/binary"
	"fmt"
	"net"
	"time"

	"github.com/cilium/ebpf/link"
	"github.com/cilium/ebpf/ringbuf"
)

//go:generate go run github.com/cilium/ebpf/cmd/bpf2go -cc clang-14 Connect bpf/connect.bpf.c -- -I/usr/include/x86_64-linux-gnu

type Event struct {
	Pid       uint32
	Uid       uint32
	Gid       uint32
	Comm      string
	Family    uint16
	DPort     uint16
	DAddr     string
	CgroupID  uint64
	Timestamp time.Time
}

type Probe struct {
	objs     ConnectObjects
	link     link.Link
	reader   *ringbuf.Reader
	stopChan chan struct{}
}

func NewProbe() (*Probe, error) {
	var objs ConnectObjects
	if err := LoadConnectObjects(&objs, nil); err != nil {
		return nil, fmt.Errorf("loading objects: %v", err)
	}

	tp, err := link.Tracepoint("syscalls", "sys_enter_connect", objs.TracepointSysEnterConnect, nil)
	if err != nil {
		objs.Close()
		return nil, fmt.Errorf("linking tracepoint: %v", err)
	}

	rd, err := ringbuf.NewReader(objs.Rb)
	if err != nil {
		tp.Close()
		objs.Close()
		return nil, fmt.Errorf("creating ringbuf reader: %v", err)
	}

	return &Probe{
		objs:     objs,
		link:     tp,
		reader:   rd,
		stopChan: make(chan struct{}),
	}, nil
}

func (p *Probe) Read() (Event, error) {
	record, err := p.reader.Read()
	if err != nil {
		return Event{}, err
	}

	var e struct {
		Pid       uint32
		Uid       uint32
		Gid       uint32
		Comm      [16]byte
		Family    uint16
		DPort     uint16
		Daddr4    uint32
		Daddr6    [16]uint8
		CgroupID  uint64
		Timestamp uint64
	}

	if err := binary.Read(&record.RawSample, binary.LittleEndian, &e); err != nil {
		return Event{}, err
	}

	var daddr string
	if e.Family == 2 {
		daddr = net.IPv4(byte(e.Daddr4), byte(e.Daddr4>>8), byte(e.Daddr4>>16), byte(e.Daddr4>>24)).String()
	} else if e.Family == 10 {
		daddr = net.IP(e.Daddr6[:]).String()
	} else {
		daddr = "unknown"
	}

	comm := string(e.Comm[:])
	for i, c := range comm {
		if c == 0 {
			comm = comm[:i]
			break
		}
	}

	return Event{
		Pid:       e.Pid,
		Uid:       e.Uid,
		Gid:       e.Gid,
		Comm:      comm,
		Family:    e.Family,
		DPort:     e.DPort,
		DAddr:     daddr,
		CgroupID:  e.CgroupID,
		Timestamp: time.Now(),
	}, nil
}

func (p *Probe) Close() {
	close(p.stopChan)
	p.reader.Close()
	p.link.Close()
	p.objs.Close()
}
