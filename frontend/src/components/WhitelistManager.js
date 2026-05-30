import React, { useState, useEffect } from 'react';
import {
  Table,
  Button,
  Modal,
  Form,
  Input,
  InputNumber,
  Space,
  Popconfirm,
  message,
  Card,
  Typography,
} from 'antd';
import { PlusOutlined, EditOutlined, DeleteOutlined } from '@ant-design/icons';
import {
  getWhitelists,
  createWhitelist,
  updateWhitelist,
  deleteWhitelist,
} from '../services/api';

const { Title } = Typography;

const WhitelistManager = () => {
  const [whitelists, setWhitelists] = useState([]);
  const [loading, setLoading] = useState(false);
  const [modalVisible, setModalVisible] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form] = Form.useForm();

  const fetchWhitelists = async () => {
    setLoading(true);
    try {
      const response = await getWhitelists();
      setWhitelists(response.data);
    } catch (error) {
      message.error('获取白名单失败');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchWhitelists();
  }, []);

  const handleAdd = () => {
    setEditingId(null);
    form.resetFields();
    setModalVisible(true);
  };

  const handleEdit = (record) => {
    setEditingId(record.id);
    form.setFieldsValue(record);
    setModalVisible(true);
  };

  const handleDelete = async (id) => {
    try {
      await deleteWhitelist(id);
      message.success('删除成功');
      fetchWhitelists();
    } catch (error) {
      message.error('删除失败');
    }
  };

  const handleSubmit = async (values) => {
    try {
      if (editingId) {
        await updateWhitelist(editingId, values);
        message.success('更新成功');
      } else {
        await createWhitelist(values);
        message.success('添加成功');
      }
      setModalVisible(false);
      fetchWhitelists();
    } catch (error) {
      message.error('操作失败');
    }
  };

  const columns = [
    {
      title: '名称',
      dataIndex: 'name',
      key: 'name',
    },
    {
      title: '容器ID',
      dataIndex: 'containerId',
      key: 'containerId',
      render: (id) => id || '所有容器',
    },
    {
      title: '容器名称',
      dataIndex: 'containerName',
      key: 'containerName',
      render: (name) => name || '-',
    },
    {
      title: '目的IP',
      dataIndex: 'destIp',
      key: 'destIp',
    },
    {
      title: '目的端口',
      dataIndex: 'destPort',
      key: 'destPort',
      render: (port) => port || '所有端口',
    },
    {
      title: '描述',
      dataIndex: 'description',
      key: 'description',
    },
    {
      title: '操作',
      key: 'action',
      render: (_, record) => (
        <Space>
          <Button
            type="link"
            icon={<EditOutlined />}
            onClick={() => handleEdit(record)}
          >
            编辑
          </Button>
          <Popconfirm
            title="确定删除?"
            onConfirm={() => handleDelete(record.id)}
            okText="确定"
            cancelText="取消"
          >
            <Button type="link" danger icon={<DeleteOutlined />}>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <Card>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>
          白名单管理
        </Title>
        <Button type="primary" icon={<PlusOutlined />} onClick={handleAdd}>
          添加白名单
        </Button>
      </div>
      <Table
        columns={columns}
        dataSource={whitelists}
        rowKey="id"
        loading={loading}
        pagination={{ pageSize: 10 }}
      />
      <Modal
        title={editingId ? '编辑白名单' : '添加白名单'}
        open={modalVisible}
        onCancel={() => setModalVisible(false)}
        footer={null}
      >
        <Form form={form} layout="vertical" onFinish={handleSubmit}>
          <Form.Item
            name="name"
            label="名称"
            rules={[{ required: true, message: '请输入名称' }]}
          >
            <Input placeholder="请输入白名单名称" />
          </Form.Item>
          <Form.Item name="containerId" label="容器ID">
            <Input placeholder="留空表示所有容器" />
          </Form.Item>
          <Form.Item name="containerName" label="容器名称">
            <Input placeholder="容器名称" />
          </Form.Item>
          <Form.Item
            name="destIp"
            label="目的IP"
            rules={[{ required: true, message: '请输入目的IP' }]}
          >
            <Input placeholder="请输入目的IP地址" />
          </Form.Item>
          <Form.Item name="destPort" label="目的端口">
            <InputNumber
              style={{ width: '100%' }}
              placeholder="留空表示所有端口"
              min={1}
              max={65535}
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="请输入描述" />
          </Form.Item>
          <Form.Item>
            <Space style={{ width: '100%', justifyContent: 'flex-end' }}>
              <Button onClick={() => setModalVisible(false)}>取消</Button>
              <Button type="primary" htmlType="submit">
                确定
              </Button>
            </Space>
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
};

export default WhitelistManager;
