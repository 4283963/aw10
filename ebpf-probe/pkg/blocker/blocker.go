package blocker

import (
	"fmt"
	"log"
	"os/exec"
	"sync"

	pb "github.com/container-audit/ebpf-probe/pb"
)

type RuleKey struct {
	ContainerID string
	DestIP      string
	DestPort    int
	Protocol    string
}

type Blocker struct {
	rules    map[RuleKey]*pb.BlockInstruction
	rulesMu  sync.RWMutex
	executor *NetfilterExecutor
}

func NewBlocker() *Blocker {
	return &Blocker{
		rules:    make(map[RuleKey]*pb.BlockInstruction),
		executor: NewNetfilterExecutor(),
	}
}

func (b *Blocker) HandleInstruction(inst *pb.BlockInstruction) (bool, string) {
	if inst == nil {
		return false, "nil instruction"
	}

	key := RuleKey{
		ContainerID: inst.ContainerId,
		DestIP:      inst.DestIp,
		DestPort:    int(inst.DestPort),
		Protocol:    inst.Protocol,
	}

	log.Printf("[Blocker] Received instruction: action=%s container=%s dest=%s:%d protocol=%s",
		inst.Action, inst.ContainerId, inst.DestIp, inst.DestPort, inst.Protocol)

	var success bool
	var message string

	switch inst.Action {
	case "BLOCK":
		success, message = b.addRule(key, inst)
	case "UNBLOCK":
		success, message = b.removeRule(key)
	default:
		return false, fmt.Sprintf("unknown action: %s", inst.Action)
	}

	return success, message
}

func (b *Blocker) addRule(key RuleKey, inst *pb.BlockInstruction) (bool, string) {
	b.rulesMu.Lock()
	defer b.rulesMu.Unlock()

	if _, exists := b.rules[key]; exists {
		return true, "rule already exists"
	}

	pid, err := b.getContainerPID(key.ContainerID)
	if err != nil {
		return false, fmt.Sprintf("failed to get container PID: %v", err)
	}

	err = b.executor.BlockTraffic(pid, key.DestIP, key.DestPort, key.Protocol)
	if err != nil {
		return false, fmt.Sprintf("iptables failed: %v", err)
	}

	b.rules[key] = inst
	log.Printf("[Blocker] Block rule added: container=%s -> %s:%d",
		key.ContainerID, key.DestIP, key.DestPort)
	return true, "block rule applied successfully"
}

func (b *Blocker) removeRule(key RuleKey) (bool, string) {
	b.rulesMu.Lock()
	defer b.rulesMu.Unlock()

	if _, exists := b.rules[key]; !exists {
		return true, "rule does not exist"
	}

	pid, err := b.getContainerPID(key.ContainerID)
	if err != nil {
		return false, fmt.Sprintf("failed to get container PID: %v", err)
	}

	err = b.executor.UnblockTraffic(pid, key.DestIP, key.DestPort, key.Protocol)
	if err != nil {
		return false, fmt.Sprintf("iptables failed: %v", err)
	}

	delete(b.rules, key)
	log.Printf("[Blocker] Block rule removed: container=%s -> %s:%d",
		key.ContainerID, key.DestIP, key.DestPort)
	return true, "block rule removed successfully"
}

func (b *Blocker) getContainerPID(containerID string) (int, error) {
	cmd := exec.Command("docker", "inspect", "-f", "{{.State.Pid}}", containerID)
	output, err := cmd.Output()
	if err != nil {
		return 0, fmt.Errorf("docker inspect failed: %v", err)
	}

	var pid int
	fmt.Sscanf(string(output), "%d", &pid)
	if pid == 0 {
		return 0, fmt.Errorf("invalid PID for container %s", containerID)
	}
	return pid, nil
}

func (b *Blocker) GetActiveRules() []RuleKey {
	b.rulesMu.RLock()
	defer b.rulesMu.RUnlock()
	keys := make([]RuleKey, 0, len(b.rules))
	for k := range b.rules {
		keys = append(keys, k)
	}
	return keys
}
