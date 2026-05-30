# 容器网络外联监控审计平台

基于 eBPF 的容器非法外联监控审计系统，实时捕获 Docker 容器的网络连接并进行安全审计。

## 系统架构

```
┌─────────────────────────────────────────────────────────────────┐
│                     宿主机 (Host)                               │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │                  eBPF 探针端                             │  │
│  │  ┌──────────┐     ┌─────────────┐     ┌─────────────┐  │  │
│  │  │  BPF     │────▶│  Go 用户态  │────▶│  gRPC 客户端 │  │  │
│  │  │  内核态  │     │  程序       │     │             │  │  │
│  │  └──────────┘     └─────────────┘     └─────────────┘  │  │
│  │         │                        ▲                      │  │
│  │         ▼                        │                      │  │
│  │  sys_enter_connect         cgroup 识别                  │  │
│  └──────────────────────────────────────────────────────────┘  │
│                              │                                  │
│                              │ gRPC (50051)                     │
└──────────────────────────────┼──────────────────────────────────┘
                               │
                               ▼
┌─────────────────────────────────────────────────────────────────┐
│                     Web 管理后台                                │
│  ┌─────────────────┐    ┌─────────────┐    ┌──────────────┐  │
│  │  Spring Boot    │    │  WebSocket  │    │   React      │  │
│  │  - gRPC 服务    │    │  实时推送    │    │   - 拓扑图   │  │
│  │  - 白名单匹配   │    └─────────────┘    │   - 日志查询 │  │
│  │  - 连接审计     │                       │   - 白名单   │  │
│  └─────────────────┘                       └──────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

## 项目结构

```
aw10/
├── ebpf-probe/           # eBPF 探针端
│   ├── bpf/              # BPF 内核态代码 (C)
│   │   └── connect.bpf.c
│   ├── cmd/              # 主程序入口
│   │   └── main.go
│   ├── pkg/              # Go 包
│   │   ├── ebpf/         # eBPF 加载和事件读取
│   │   ├── container/    # 容器信息识别
│   │   └── grpc/         # gRPC 客户端
│   └── go.mod
├── backend/              # Spring Boot 后端
│   ├── src/main/java/com/container/audit/
│   │   ├── grpc/         # gRPC 服务实现
│   │   ├── service/      # 业务逻辑
│   │   ├── controller/   # REST API
│   │   ├── entity/       # JPA 实体
│   │   ├── repository/   # 数据访问
│   │   └── config/       # 配置
│   └── pom.xml
├── frontend/             # React 前端
│   ├── src/
│   │   ├── components/   # React 组件
│   │   ├── hooks/        # 自定义 Hooks
│   │   └── services/     # API 服务
│   └── package.json
└── proto/                # gRPC 协议定义
    └── connection.proto
```

## 技术栈

### eBPF 探针端
- **C 语言**: eBPF 内核态程序，Hook `sys_enter_connect` 系统调用
- **Go 语言**: 用户态程序，加载 eBPF 程序并读取 Ring Buffer 事件
- **cilium/ebpf**: eBPF Go 库
- **Docker API**: 容器信息识别
- **gRPC**: 流式上报连接数据

### Web 管理后台
- **Spring Boot 3.2**: Java 后端框架
- **gRPC Java**: gRPC 服务端
- **Spring Data JPA**: 数据持久化
- **H2**: 内存数据库
- **WebSocket (STOMP)**: 实时数据推送
- **React 18**: 前端框架
- **Ant Design**: UI 组件库
- **vis-network**: 网络拓扑图
- **SockJS + STOMP**: WebSocket 客户端

## 功能特性

### eBPF 探针
- ✅ 内核态 Hook `sys_enter_connect` 系统调用
- ✅ 捕获 TCP 连接的源/目的 IP 和端口
- ✅ 获取进程 PID、命令名、cgroup ID
- ✅ Ring Buffer 高性能事件传输
- ✅ 通过 cgroup 识别容器 ID 和名称
- ✅ gRPC 流式上报连接数据

### 后端服务
- ✅ gRPC 服务接收连接上报
- ✅ 白名单规则匹配引擎
- ✅ 连接审计日志存储
- ✅ WebSocket 实时推送事件
- ✅ REST API 接口
- ✅ 非法连接告警

### 前端界面
- ✅ 实时监控面板（统计数据）
- ✅ 容器网络拓扑图（vis-network）
- ✅ 连接日志查询和筛选
- ✅ 白名单 CRUD 管理
- ✅ WebSocket 实时数据更新

## 快速开始

### 1. 启动 Spring Boot 后端

```bash
cd backend
./mvnw spring-boot:run
```

后端服务:
- HTTP API: http://localhost:8080
- gRPC 服务: localhost:50051
- H2 Console: http://localhost:8080/h2-console

### 2. 启动 React 前端

```bash
cd frontend
npm install
npm start
```

访问 http://localhost:3000

### 3. 编译并运行 eBPF 探针

**注意**: eBPF 程序需要在 Linux 系统上运行，且需要 root 权限。

```bash
cd ebpf-probe

# 生成 eBPF 代码
go generate ./pkg/ebpf/...

# 编译
go build -o bin/audit-probe ./cmd/

# 运行 (需要 root)
sudo ./bin/audit-probe -server localhost:50051
```

## API 接口

### 连接审计

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /api/audit/connections | 获取所有连接日志 |
| GET | /api/audit/connections/illegal | 获取非法连接 |
| GET | /api/audit/connections/container/{id} | 按容器查询连接 |
| GET | /api/audit/topology | 获取拓扑数据 |

### 白名单管理

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /api/whitelist | 获取白名单列表 |
| GET | /api/whitelist/{id} | 获取单个白名单 |
| POST | /api/whitelist | 创建白名单 |
| PUT | /api/whitelist/{id} | 更新白名单 |
| DELETE | /api/whitelist/{id} | 删除白名单 |

## 白名单规则

白名单匹配逻辑:
1. 精确匹配: 容器ID + 目的IP + 目的端口
2. 端口通配: 容器ID + 目的IP (端口为 null 表示所有端口)
3. 容器通配: 容器ID 为空表示所有容器

## 部署说明

### 系统要求
- Linux Kernel >= 5.4 (支持 eBPF CO-RE)
- Docker 已安装并运行
- root 权限运行 eBPF 探针

### 生产部署建议
1. 使用 PostgreSQL/MySQL 替代 H2 内存数据库
2. 配置 TLS 加密 gRPC 通信
3. 添加用户认证和权限控制
4. 配置告警通知 (邮件/钉钉/企业微信)
5. 数据持久化和备份策略

## 开发计划

- [ ] 支持 UDP 连接监控
- [ ] 进程树追溯
- [ ] DNS 查询监控
- [ ] HTTP 协议解析
- [ ] 威胁情报集成
- [ ] 多租户支持
- [ ] 审计报表导出
