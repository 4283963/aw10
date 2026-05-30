#include "vmlinux.h"
#include <bpf/bpf_helpers.h>
#include <bpf/bpf_core_read.h>
#include <bpf/bpf_tracing.h>

char LICENSE[] SEC("license") = "Dual BSD/GPL";

#define MAX_COMM_LEN 16
#define TASK_COMM_LEN 16

struct event {
    __u32 pid;
    __u32 uid;
    __u32 gid;
    char comm[TASK_COMM_LEN];
    __u16 family;
    __u16 dport;
    __u32 daddr4;
    __u8 daddr6[16];
    __u64 cgroup_id;
    __u64 timestamp;
};

struct {
    __uint(type, BPF_MAP_TYPE_RINGBUF);
    __uint(max_entries, 256 * 1024);
} rb SEC(".maps");

static __always_inline int get_ip_port(struct socket *sock, struct event *e) {
    struct sock *sk = BPF_CORE_READ(sock, sk);
    if (!sk) return -1;

    __u16 family = BPF_CORE_READ(sk, __sk_common.skc_family);
    e->family = family;

    if (family == AF_INET) {
        e->dport = bpf_ntohs(BPF_CORE_READ(sk, __sk_common.skc_dport));
        e->daddr4 = BPF_CORE_READ(sk, __sk_common.skc_daddr);
    } else if (family == AF_INET6) {
        e->dport = bpf_ntohs(BPF_CORE_READ(sk, __sk_common.skc_dport));
        bpf_probe_read_kernel(&e->daddr6, sizeof(e->daddr6),
            BPF_CORE_READ(sk, __sk_common.skc_v6_daddr.in6_u.u6_addr32));
    }

    return 0;
}

SEC("tracepoint/syscalls/sys_enter_connect")
int tracepoint_sys_enter_connect(struct trace_event_raw_sys_enter *ctx) {
    struct socket *sock = (struct socket *)ctx->args[0];
    struct event *e;

    e = bpf_ringbuf_reserve(&rb, sizeof(*e), 0);
    if (!e) return 0;

    __u64 id = bpf_get_current_pid_tgid();
    e->pid = id >> 32;
    e->uid = bpf_get_current_uid_gid() & 0xffffffff;
    e->gid = bpf_get_current_uid_gid() >> 32;
    e->timestamp = bpf_ktime_get_ns();
    bpf_get_current_comm(&e->comm, sizeof(e->comm));

    struct task_struct *task = (struct task_struct *)bpf_get_current_task();
    e->cgroup_id = BPF_CORE_READ(task, cgroups, subsys[0], cgroup, kn, id);

    get_ip_port(sock, e);

    bpf_ringbuf_submit(e, 0);
    return 0;
}
