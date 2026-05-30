package blocker

import (
	"fmt"
	"log"
	"os/exec"
	"strings"
	"sync"
)

type NetfilterExecutor struct {
	rulesMap   map[string]bool
	rulesMapMu sync.Mutex
}

func NewNetfilterExecutor() *NetfilterExecutor {
	return &NetfilterExecutor{
		rulesMap: make(map[string]bool),
	}
}

func (n *NetfilterExecutor) BlockTraffic(containerPID int, destIP string, destPort int, protocol string) error {
	ruleSpec := n.buildRuleSpec(destIP, destPort, protocol, true)

	exists, err := n.checkRuleExists(containerPID, ruleSpec)
	if err != nil {
		log.Printf("[Netfilter] Warning: failed to check rule existence: %v", err)
	}
	if exists {
		log.Printf("[Netfilter] Rule already exists, skipping: %s", ruleSpec)
		return nil
	}

	err = n.execInNetNS(containerPID, "iptables", "-A", "OUTPUT",
		"-d", destIP,
		"-p", strings.ToLower(protocol),
		"--dport", fmt.Sprintf("%d", destPort),
		"-j", "DROP")

	if err != nil {
		return fmt.Errorf("failed to add iptables rule: %v", err)
	}

	n.rulesMapMu.Lock()
	n.rulesMap[fmt.Sprintf("%d-%s", containerPID, ruleSpec)] = true
	n.rulesMapMu.Unlock()

	log.Printf("[Netfilter] Block rule added: PID=%d -> %s:%d/%s", containerPID, destIP, destPort, protocol)
	return nil
}

func (n *NetfilterExecutor) UnblockTraffic(containerPID int, destIP string, destPort int, protocol string) error {
	ruleSpec := n.buildRuleSpec(destIP, destPort, protocol, true)

	err := n.execInNetNS(containerPID, "iptables", "-D", "OUTPUT",
		"-d", destIP,
		"-p", strings.ToLower(protocol),
		"--dport", fmt.Sprintf("%d", destPort),
		"-j", "DROP")

	if err != nil {
		return fmt.Errorf("failed to remove iptables rule: %v", err)
	}

	n.rulesMapMu.Lock()
	delete(n.rulesMap, fmt.Sprintf("%d-%s", containerPID, ruleSpec))
	n.rulesMapMu.Unlock()

	log.Printf("[Netfilter] Block rule removed: PID=%d -> %s:%d/%s", containerPID, destIP, destPort, protocol)
	return nil
}

func (n *NetfilterExecutor) checkRuleExists(containerPID int, ruleSpec string) (bool, error) {
	output, err := n.execInNetNSWithOutput(containerPID, "iptables", "-S", "OUTPUT")
	if err != nil {
		return false, err
	}
	return strings.Contains(output, ruleSpec), nil
}

func (n *NetfilterExecutor) buildRuleSpec(destIP string, destPort int, protocol string, isBlock bool) string {
	action := "DROP"
	return fmt.Sprintf("-A OUTPUT -d %s -p %s --dport %d -j %s",
		destIP, strings.ToLower(protocol), destPort, action)
}

func (n *NetfilterExecutor) execInNetNS(pid int, args ...string) error {
	nsenterArgs := []string{"-t", fmt.Sprintf("%d", pid), "-n", "--"}
	nsenterArgs = append(nsenterArgs, args...)

	cmd := exec.Command("nsenter", nsenterArgs...)
	output, err := cmd.CombinedOutput()
	if err != nil {
		return fmt.Errorf("nsenter error: %v, output: %s", err, string(output))
	}
	return nil
}

func (n *NetfilterExecutor) execInNetNSWithOutput(pid int, args ...string) (string, error) {
	nsenterArgs := []string{"-t", fmt.Sprintf("%d", pid), "-n", "--"}
	nsenterArgs = append(nsenterArgs, args...)

	cmd := exec.Command("nsenter", nsenterArgs...)
	output, err := cmd.CombinedOutput()
	if err != nil {
		return "", fmt.Errorf("nsenter error: %v", err)
	}
	return string(output), nil
}
