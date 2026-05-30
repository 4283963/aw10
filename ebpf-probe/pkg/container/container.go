package container

import (
	"context"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/docker/docker/api/types"
	"github.com/docker/docker/client"
)

type Info struct {
	ID       string
	Name     string
	Pid      int
	CgroupID uint64
}

type Resolver struct {
	dockerClient *client.Client
	cache        map[uint64]*Info
	cacheMutex   sync.RWMutex
}

func NewResolver() (*Resolver, error) {
	cli, err := client.NewClientWithOpts(client.FromEnv, client.WithAPIVersionNegotiation())
	if err != nil {
		return nil, err
	}

	r := &Resolver{
		dockerClient: cli,
		cache:        make(map[uint64]*Info),
	}

	go r.refreshCache()
	return r, nil
}

func (r *Resolver) refreshCache() {
	ticker := time.NewTicker(5 * time.Second)
	defer ticker.Stop()

	for range ticker.C {
		r.updateContainerCache()
	}
}

func (r *Resolver) updateContainerCache() {
	ctx := context.Background()
	containers, err := r.dockerClient.ContainerList(ctx, types.ContainerListOptions{})
	if err != nil {
		return
	}

	newCache := make(map[uint64]*Info)

	for _, c := range containers {
		containerJSON, err := r.dockerClient.ContainerInspect(ctx, c.ID)
		if err != nil {
			continue
		}

		cgroupID, err := r.getCgroupID(containerJSON.ID)
		if err != nil {
			continue
		}

		name := strings.TrimPrefix(c.Names[0], "/")
		newCache[cgroupID] = &Info{
			ID:       c.ID[:12],
			Name:     name,
			Pid:      containerJSON.State.Pid,
			CgroupID: cgroupID,
		}
	}

	r.cacheMutex.Lock()
	r.cache = newCache
	r.cacheMutex.Unlock()
}

func (r *Resolver) getCgroupID(containerID string) (uint64, error) {
	cgroupPath := fmt.Sprintf("/sys/fs/cgroup/system.slice/docker-%s.scope", containerID)
	if _, err := os.Stat(cgroupPath); os.IsNotExist(err) {
		cgroupPath = fmt.Sprintf("/sys/fs/cgroup/docker/%s", containerID)
	}

	content, err := os.ReadFile(filepath.Join(cgroupPath, "cgroup.procs"))
	if err != nil {
		return 0, err
	}

	_ = content
	return r.readCgroupID(cgroupPath)
}

func (r *Resolver) readCgroupID(path string) (uint64, error) {
	content, err := os.ReadFile(filepath.Join(path, "cgroup.controllers"))
	if err != nil {
		return 0, err
	}
	_ = content

	f, err := os.Open(path)
	if err != nil {
		return 0, err
	}
	defer f.Close()

	fi, err := f.Stat()
	if err != nil {
		return 0, err
	}

	return uint64(fi.Sys().(interface{ Ino() uint64 }).Ino()), nil
}

var cgroupRegex = regexp.MustCompile(`docker-([a-f0-9]{64})\.scope`)

func (r *Resolver) Resolve(cgroupID uint64, pid int) *Info {
	r.cacheMutex.RLock()
	if info, ok := r.cache[cgroupID]; ok {
		r.cacheMutex.RUnlock()
		return info
	}
	r.cacheMutex.RUnlock()

	cgroupPath := fmt.Sprintf("/proc/%d/cgroup", pid)
	content, err := os.ReadFile(cgroupPath)
	if err != nil {
		return nil
	}

	matches := cgroupRegex.FindStringSubmatch(string(content))
	if len(matches) < 2 {
		return nil
	}

	fullID := matches[1]
	ctx := context.Background()
	containerJSON, err := r.dockerClient.ContainerInspect(ctx, fullID)
	if err != nil {
		return nil
	}

	name := strings.TrimPrefix(containerJSON.Name, "/")
	info := &Info{
		ID:       fullID[:12],
		Name:     name,
		Pid:      containerJSON.State.Pid,
		CgroupID: cgroupID,
	}

	r.cacheMutex.Lock()
	r.cache[cgroupID] = info
	r.cacheMutex.Unlock()

	return info
}

func (r *Resolver) Close() {
	if r.dockerClient != nil {
		r.dockerClient.Close()
	}
}
