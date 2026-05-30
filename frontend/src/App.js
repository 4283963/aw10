import React, { useEffect, useState } from 'react';
import {
  Layout,
  Menu,
  Typography,
  Badge,
  Statistic,
  Row,
  Col,
  Card,
  Space,
  Progress,
  Alert,
} from 'antd';
import {
  DashboardOutlined,
  UnorderedListOutlined,
  SafetyOutlined,
  LinkOutlined,
  WarningOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import TopologyGraph from './components/TopologyGraph';
import ConnectionLog from './components/ConnectionLog';
import WhitelistManager from './components/WhitelistManager';
import useWebSocket from './hooks/useWebSocket';
import { getConnections, getQueueMetrics } from './services/api';

const { Header, Content, Sider } = Layout;
const { Title } = Typography;

const App = () => {
  const [activeKey, setActiveKey] = useState('dashboard');
  const { connections: realtimeConnections, blocks, connected, setConnections } = useWebSocket();
  const [initialConnections, setInitialConnections] = useState([]);
  const [metrics, setMetrics] = useState(null);

  useEffect(() => {
    const fetchInitialData = async () => {
      try {
        const response = await getConnections();
        setInitialConnections(response.data);
        setConnections(response.data);
      } catch (error) {
        console.error('Failed to fetch initial connections:', error);
      }
    };
    fetchInitialData();
  }, [setConnections]);

  useEffect(() => {
    const fetchMetrics = async () => {
      try {
        const response = await getQueueMetrics();
        setMetrics(response.data);
      } catch (error) {
        console.error('Failed to fetch metrics:', error);
      }
    };
    fetchMetrics();
    const interval = setInterval(fetchMetrics, 2000);
    return () => clearInterval(interval);
  }, []);

  const allConnections = realtimeConnections.length > 0 ? realtimeConnections : initialConnections;
  const illegalCount = allConnections.filter((c) => !c.allowed).length;
  const containerCount = new Set(allConnections.map((c) => c.containerId)).size;
  const destCount = new Set(allConnections.map((c) => c.destIp)).size;

  const menuItems = [
    {
      key: 'dashboard',
      icon: <DashboardOutlined />,
      label: '监控面板',
    },
    {
      key: 'connections',
      icon: <UnorderedListOutlined />,
      label: '连接日志',
    },
    {
      key: 'whitelist',
      icon: <SafetyOutlined />,
      label: '白名单管理',
    },
  ];

  const renderMetrics = () => {
    if (!metrics) return null;

    const queueUsage = metrics.queueCapacity > 0
      ? Math.round((metrics.queueSize / metrics.queueCapacity) * 100)
      : 0;

    return (
      <Row gutter={16}>
        <Col span={6}>
          <Card>
            <Statistic
              title="队列使用率"
              value={queueUsage}
              suffix="%"
              prefix={<ThunderboltOutlined />}
              valueStyle={{ color: queueUsage > 80 ? '#ff4d4f' : queueUsage > 50 ? '#faad14' : '#52c41a' }}
            />
            <Progress
              percent={queueUsage}
              showInfo={false}
              strokeColor={queueUsage > 80 ? '#ff4d4f' : queueUsage > 50 ? '#faad14' : '#52c41a'}
              size="small"
            />
          </Card>
        </Col>
        <Col span={6}>
          <Card>
            <Statistic
              title="已处理"
              value={metrics.processedTotal || 0}
              valueStyle={{ color: '#1890ff' }}
            />
          </Card>
        </Col>
        <Col span={6}>
          <Card>
            <Statistic
              title="丢弃数"
              value={metrics.droppedTotal || 0}
              prefix={<WarningOutlined />}
              valueStyle={{ color: metrics.droppedTotal > 0 ? '#ff4d4f' : '#52c41a' }}
            />
          </Card>
        </Col>
        <Col span={6}>
          <Card>
            <Statistic
              title="建议速率"
              value={metrics.suggestedRate || 20000}
              suffix="/s"
              valueStyle={{ color: metrics.overload ? '#ff4d4f' : '#52c41a' }}
            />
          </Card>
        </Col>
      </Row>
    );
  };

  const renderContent = () => {
    switch (activeKey) {
      case 'dashboard':
        return (
          <Space direction="vertical" size="large" style={{ width: '100%' }}>
            {metrics && metrics.overload && (
              <Alert
                message="系统过载告警"
                description={`处理队列使用率过高，建议探针降低上报速率至 ${metrics.suggestedRate}/s。当前已丢弃 ${metrics.droppedTotal} 条事件。`}
                type="error"
                showIcon
                closable
              />
            )}
            <Row gutter={16}>
              <Col span={6}>
                <Card>
                  <Statistic
                    title="连接总数"
                    value={allConnections.length}
                    prefix={<LinkOutlined />}
                    valueStyle={{ color: '#1890ff' }}
                  />
                </Card>
              </Col>
              <Col span={6}>
                <Card>
                  <Statistic
                    title="容器数量"
                    value={containerCount}
                    prefix={<DashboardOutlined />}
                    valueStyle={{ color: '#52c41a' }}
                  />
                </Card>
              </Col>
              <Col span={6}>
                <Card>
                  <Statistic
                    title="目标地址数"
                    value={destCount}
                    prefix={<SafetyOutlined />}
                    valueStyle={{ color: '#722ed1' }}
                  />
                </Card>
              </Col>
              <Col span={6}>
                <Card>
                  <Statistic
                    title="非法连接"
                    value={illegalCount}
                    prefix={<WarningOutlined />}
                    valueStyle={{ color: '#ff4d4f' }}
                  />
                </Card>
              </Col>
            </Row>
            {renderMetrics()}
            <TopologyGraph connections={allConnections.slice(0, 50)} activeBlocks={blocks} />
            <ConnectionLog connections={allConnections} />
          </Space>
        );
      case 'connections':
        return <ConnectionLog connections={allConnections} />;
      case 'whitelist':
        return <WhitelistManager />;
      default:
        return null;
    }
  };

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Header
        style={{
          background: '#001529',
          display: 'flex',
          alignItems: 'center',
          padding: '0 24px',
        }}
      >
        <Title
          level={3}
          style={{ color: '#fff', margin: 0, marginRight: 'auto' }}
        >
          容器网络外联监控审计平台
        </Title>
        {metrics && metrics.overload && (
          <Badge status="error" text="过载" style={{ color: '#ff4d4f', marginRight: 16 }} />
        )}
        <Badge
          status={connected ? 'success' : 'error'}
          text={connected ? '实时连接中' : '连接断开'}
          style={{ color: '#fff' }}
        />
      </Header>
      <Layout>
        <Sider width={200} style={{ background: '#fff' }}>
          <Menu
            mode="inline"
            selectedKeys={[activeKey]}
            onSelect={({ key }) => setActiveKey(key)}
            style={{ height: '100%', borderRight: 0 }}
            items={menuItems}
          />
        </Sider>
        <Layout style={{ padding: '24px' }}>
          <Content>{renderContent()}</Content>
        </Layout>
      </Layout>
    </Layout>
  );
};

export default App;
