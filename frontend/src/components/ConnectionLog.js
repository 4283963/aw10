import React from 'react';
import { Table, Tag, Card, Typography } from 'antd';
import dayjs from 'dayjs';

const { Title } = Typography;

const ConnectionLog = ({ connections = [] }) => {
  const columns = [
    {
      title: '时间',
      dataIndex: 'timestamp',
      key: 'timestamp',
      width: 180,
      render: (t) => dayjs(t).format('YYYY-MM-DD HH:mm:ss'),
      sorter: (a, b) => new Date(a.timestamp) - new Date(b.timestamp),
    },
    {
      title: '容器',
      dataIndex: 'containerName',
      key: 'containerName',
      width: 120,
      render: (name, record) => (
        <Tag color="blue">
          {name || record.containerId?.substring(0, 8)}
        </Tag>
      ),
    },
    {
      title: '源IP',
      dataIndex: 'srcIp',
      key: 'srcIp',
      width: 120,
    },
    {
      title: '目的IP',
      dataIndex: 'destIp',
      key: 'destIp',
      width: 140,
    },
    {
      title: '端口',
      dataIndex: 'destPort',
      key: 'destPort',
      width: 80,
    },
    {
      title: '协议',
      dataIndex: 'protocol',
      key: 'protocol',
      width: 80,
    },
    {
      title: '进程',
      dataIndex: 'comm',
      key: 'comm',
      width: 100,
    },
    {
      title: '状态',
      dataIndex: 'allowed',
      key: 'allowed',
      width: 100,
      render: (allowed) => (
        <Tag color={allowed ? 'green' : 'red'}>
          {allowed ? '允许' : '非法'}
        </Tag>
      ),
      filters: [
        { text: '允许', value: true },
        { text: '非法', value: false },
      ],
      onFilter: (value, record) => record.allowed === value,
    },
  ];

  return (
    <Card>
      <Title level={4} style={{ marginBottom: 16 }}>
        连接日志
      </Title>
      <Table
        columns={columns}
        dataSource={connections}
        rowKey="id"
        pagination={{
          pageSize: 10,
          showSizeChanger: true,
          showQuickJumper: true,
        }}
        scroll={{ x: 1000 }}
        size="small"
      />
    </Card>
  );
};

export default ConnectionLog;
