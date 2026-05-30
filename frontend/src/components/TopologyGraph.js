import React, { useEffect, useRef, useState, useCallback } from 'react';
import { Network } from 'vis-network/standalone';
import 'vis-network/styles/vis-network.css';
import {
  Card,
  Typography,
  Modal,
  Form,
  Input,
  InputNumber,
  Button,
  message,
  Popconfirm,
  Tag,
} from 'antd';
import { StopOutlined, PlayCircleOutlined } from '@ant-design/icons';
import { blockConnection, unblockConnection, getActiveBlockRules } from '../services/api';

const { Title, Text } = Typography;
const { TextArea } = Input;

const TopologyGraph = ({ connections = [], activeBlocks = [] }) => {
  const containerRef = useRef(null);
  const networkRef = useRef(null);
  const nodesRef = useRef(new Map());
  const edgesRef = useRef(new Map());

  const [blockModalVisible, setBlockModalVisible] = useState(false);
  const [selectedNode, setSelectedNode] = useState(null);
  const [selectedEdge, setSelectedEdge] = useState(null);
  const [form] = Form.useForm();
  const [loading, setLoading] = useState(false);
  const [blockRules, setBlockRules] = useState([]);

  useEffect(() => {
    const fetchBlocks = async () => {
      try {
        const response = await getActiveBlockRules();
        setBlockRules(response.data);
      } catch (error) {
        console.error('Failed to fetch block rules:', error);
      }
    };
    fetchBlocks();
  }, [activeBlocks]);

  useEffect(() => {
    if (!containerRef.current) return;

    const blockedEdges = new Set();
    blockRules.forEach((rule) => {
      if (rule.status === 'ACTIVE') {
        const key = `container-${rule.containerId}-dest-${rule.destIp}:${rule.destPort}`;
        blockedEdges.add(key);
      }
    });

    const nodes = new Map();
    const edges = new Map();

    connections.forEach((conn) => {
      const containerId = conn.containerId || 'unknown';
      const containerName = conn.containerName || containerId;
      const containerKey = `container-${containerId}`;

      if (!nodes.has(containerKey)) {
        nodes.set(containerKey, {
          id: containerKey,
          label: containerName,
          group: 'container',
          shape: 'box',
          color: {
            background: '#1890ff',
            border: '#096dd9',
          },
          font: { color: '#fff' },
          data: {
            type: 'container',
            containerId,
            containerName,
          },
        });
      }

      const destKey = `dest-${conn.destIp}`;
      const isBlocked = blockedEdges.has(
        `container-${containerId}-dest-${conn.destIp}:${conn.destPort}`
      );

      if (!nodes.has(destKey)) {
        nodes.set(destKey, {
          id: destKey,
          label: conn.destIp,
          group: 'destination',
          shape: 'ellipse',
          color: {
            background: isBlocked ? '#8c8c8c' : conn.allowed ? '#52c41a' : '#ff4d4f',
            border: isBlocked ? '#595959' : conn.allowed ? '#389e0d' : '#cf1322',
          },
          font: { color: '#fff' },
          data: {
            type: 'destination',
            destIp: conn.destIp,
          },
        });
      }

      const edgeKey = `container-${containerId}-dest-${conn.destIp}:${conn.destPort}`;
      if (!edges.has(edgeKey)) {
        edges.set(edgeKey, {
          id: edgeKey,
          from: containerKey,
          to: destKey,
          arrows: 'to',
          dashes: isBlocked,
          color: {
            color: isBlocked ? '#8c8c8c' : conn.allowed ? '#52c41a' : '#ff4d4f',
            highlight: isBlocked ? '#8c8c8c' : conn.allowed ? '#73d13d' : '#ff7875',
          },
          width: isBlocked ? 3 : 2,
          label: `${conn.destPort}${isBlocked ? ' (已阻断)' : ''}`,
          font: { align: 'middle', color: isBlocked ? '#8c8c8c' : '#595959' },
          data: {
            containerId,
            containerName,
            destIp: conn.destIp,
            destPort: conn.destPort,
            isBlocked,
            ruleId: isBlocked ? blockRules.find(
              (r) => r.containerId === containerId &&
                     r.destIp === conn.destIp &&
                     r.destPort === conn.destPort &&
                     r.status === 'ACTIVE'
            )?.id : null,
          },
        });
      }
    });

    nodesRef.current = nodes;
    edgesRef.current = edges;

    const data = {
      nodes: Array.from(nodes.values()),
      edges: Array.from(edges.values()),
    };

    const options = {
      nodes: {
        borderWidth: 2,
        size: 30,
        font: {
          size: 14,
        },
      },
      edges: {
        width: 2,
        smooth: {
          type: 'continuous',
        },
      },
      physics: {
        enabled: true,
        barnesHut: {
          gravitationalConstant: -3000,
          centralGravity: 0.3,
          springLength: 180,
          springConstant: 0.04,
          damping: 0.09,
          avoidOverlap: 0.5,
        },
      },
      interaction: {
        hover: true,
        tooltipDelay: 200,
      },
    };

    if (networkRef.current) {
      networkRef.current.setData(data);
    } else {
      networkRef.current = new Network(containerRef.current, data, options);

      networkRef.current.on('selectEdge', (params) => {
        if (params.edges.length > 0) {
          const edgeId = params.edges[0];
          const edge = edges.get(edgeId);
          if (edge && edge.data) {
            setSelectedEdge(edge.data);
            setSelectedNode(null);
          }
        }
      });

      networkRef.current.on('selectNode', (params) => {
        if (params.nodes.length > 0) {
          const nodeId = params.nodes[0];
          const node = nodes.get(nodeId);
          if (node && node.data) {
            setSelectedNode(node.data);
            setSelectedEdge(null);
          }
        }
      });

      networkRef.current.on('deselectNode', () => {
        setSelectedNode(null);
      });

      networkRef.current.on('deselectEdge', () => {
        setSelectedEdge(null);
      });
    }

    return () => {
      if (networkRef.current) {
        networkRef.current.destroy();
        networkRef.current = null;
      }
    };
  }, [connections, blockRules]);

  const handleBlock = useCallback(async () => {
    if (!selectedEdge) return;

    setLoading(true);
    try {
      const values = await form.validateFields();
      await blockConnection({
        containerId: selectedEdge.containerId,
        containerName: selectedEdge.containerName,
        destIp: selectedEdge.destIp,
        destPort: selectedEdge.destPort,
        protocol: 'TCP',
        reason: values.reason,
        ttlSeconds: values.ttlSeconds,
      });
      message.success('阻断指令已下发');
      setBlockModalVisible(false);
      form.resetFields();
    } catch (error) {
      message.error('阻断失败: ' + error.message);
    } finally {
      setLoading(false);
    }
  }, [selectedEdge, form]);

  const handleUnblock = useCallback(async (ruleId) => {
    try {
      await unblockConnection(ruleId);
      message.success('解除阻断指令已下发');
    } catch (error) {
      message.error('解除阻断失败: ' + error.message);
    }
  }, []);

  return (
    <Card>
      <Title level={4} style={{ marginBottom: 16 }}>
        网络拓扑图
        <Tag color="blue" style={{ marginLeft: 8 }}>
          点击连线执行阻断/解除
        </Tag>
      </Title>

      {selectedEdge && (
        <div style={{ marginBottom: 16, padding: 12, background: '#f5f5f5', borderRadius: 4 }}>
          <Text strong>
            已选中连接: {selectedEdge.containerName} → {selectedEdge.destIp}:{selectedEdge.destPort}
          </Text>
          {selectedEdge.isBlocked ? (
            <Popconfirm
              title="确定解除此连接的阻断?"
              onConfirm={() => handleUnblock(selectedEdge.ruleId)}
              okText="确定"
              cancelText="取消"
            >
              <Button
                type="primary"
                style={{ marginLeft: 16 }}
                icon={<PlayCircleOutlined />}
              >
                解除阻断
              </Button>
            </Popconfirm>
          ) : (
            <Button
              type="danger"
              style={{ marginLeft: 16 }}
              icon={<StopOutlined />}
              onClick={() => setBlockModalVisible(true)}
            >
              阻断此连接
            </Button>
          )}
        </div>
      )}

      <div
        ref={containerRef}
        style={{
          height: '500px',
          border: '1px solid #d9d9d9',
          borderRadius: '4px',
        }}
      />

      <Modal
        title="阻断连接确认"
        open={blockModalVisible}
        onCancel={() => setBlockModalVisible(false)}
        footer={[
          <Button key="cancel" onClick={() => setBlockModalVisible(false)}>
            取消
          </Button>,
          <Button
            key="confirm"
            type="danger"
            loading={loading}
            onClick={handleBlock}
            icon={<StopOutlined />}
          >
            确认阻断
          </Button>,
        ]}
      >
        {selectedEdge && (
          <>
            <p>
              <Text strong>容器:</Text> {selectedEdge.containerName} ({selectedEdge.containerId})
            </p>
            <p>
              <Text strong>目标:</Text> {selectedEdge.destIp}:{selectedEdge.destPort}
            </p>
            <Form form={form} layout="vertical">
              <Form.Item
                name="reason"
                label="阻断原因"
                rules={[{ required: true, message: '请输入阻断原因' }]}
              >
                <TextArea rows={3} placeholder="请输入阻断原因，如：疑似恶意IP" />
              </Form.Item>
              <Form.Item name="ttlSeconds" label="阻断时长（秒）">
                <InputNumber
                  style={{ width: '100%' }}
                  placeholder="留空表示永久阻断"
                  min={60}
                  max={365 * 24 * 3600}
                />
              </Form.Item>
            </Form>
          </>
        )}
      </Modal>
    </Card>
  );
};

export default TopologyGraph;
