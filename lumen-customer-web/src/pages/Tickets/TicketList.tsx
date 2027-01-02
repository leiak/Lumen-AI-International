/**
 * 4.64 — 客户门户「我的工单」列表页.
 *
 * 分页列表（后端强制按当前客户过滤）+ 状态/关键词筛选 + 新建工单 Modal
 * （title/description/ticketType/priority；source=PORTAL 与客户归属由后端注入）。
 * 详情跳 `/tickets/:id`。
 */

import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  Modal,
  Select,
  Space,
  Table,
  Tag,
  Typography,
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { PlusOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import {
  TICKET_PRIORITY_LABEL,
  TICKET_STATUS_LABEL,
  TICKET_TYPE_LABEL,
  portalTicketService,
} from '../../services/portalTicketService';
import type { PortalTicketView } from '../../services/portalTicketService';

const STATUS_OPTIONS = Object.entries(TICKET_STATUS_LABEL).map(([value, label]) => ({
  value,
  label,
}));

const STATUS_COLOR: Record<string, string> = {
  NEW: 'blue',
  ASSIGNED: 'cyan',
  IN_PROGRESS: 'orange',
  RESOLVED: 'green',
  CLOSED: 'default',
  CANCELLED: 'red',
};

const PRIORITY_COLOR: Record<string, string> = {
  LOW: 'default',
  NORMAL: 'blue',
  HIGH: 'orange',
  URGENT: 'red',
};

export default function TicketList() {
  const navigate = useNavigate();
  const [rows, setRows] = useState<PortalTicketView[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [pageSize] = useState(20);
  const [status, setStatus] = useState<string | undefined>();
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [createOpen, setCreateOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(
    async (targetPage = page, filters?: { status?: string; keyword?: string }) => {
      setLoading(true);
      try {
        const data = await portalTicketService.list(targetPage, pageSize, {
          status: filters?.status ?? status,
          keyword: filters?.keyword,
        });
        setRows(data.records ?? []);
        setTotal(data.total ?? 0);
        setError(null);
      } catch {
        setError('工单加载失败，请稍后重试');
        setRows([]);
      } finally {
        setLoading(false);
      }
    },
    [page, pageSize, status],
  );

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page]);

  const columns: ColumnsType<PortalTicketView> = [
    { title: '工单号', dataIndex: 'ticketNo', width: 170 },
    {
      title: '标题',
      dataIndex: 'title',
      render: (v, row) => (
        <Typography.Link onClick={() => navigate(`/tickets/${row.id}`)}>{v}</Typography.Link>
      ),
    },
    {
      title: '类型',
      dataIndex: 'ticketType',
      width: 100,
      render: (v) => (v ? TICKET_TYPE_LABEL[v] ?? v : '—'),
    },
    {
      title: '优先级',
      dataIndex: 'priority',
      width: 90,
      render: (v) =>
        v ? <Tag color={PRIORITY_COLOR[v] ?? 'default'}>{TICKET_PRIORITY_LABEL[v] ?? v}</Tag> : '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (v) =>
        v ? <Tag color={STATUS_COLOR[v] ?? 'default'}>{TICKET_STATUS_LABEL[v] ?? v}</Tag> : '—',
    },
    { title: '处理人', dataIndex: 'assigneeName', width: 120, render: (v) => v ?? '—' },
    { title: '创建时间', dataIndex: 'createdAt', width: 170, render: (v) => v ?? '—' },
  ];

  const onCreate = async () => {
    try {
      const values = await form.validateFields();
      setSubmitting(true);
      await portalTicketService.create({
        title: values.title,
        description: values.description,
        ticketType: values.ticketType,
        priority: values.priority,
      });
      message.success('工单已提交，客服会尽快处理');
      setCreateOpen(false);
      form.resetFields();
      await load(1);
    } catch {
      // 表单校验失败或提交失败：antd 已提示，保持弹窗
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Card
      title="我的工单"
      extra={
        <Space wrap>
          <Select
            allowClear
            placeholder="全部状态"
            style={{ width: 140 }}
            options={STATUS_OPTIONS}
            value={status}
            onChange={(v) => {
              setStatus(v);
              setPage(1);
              void load(1, { status: v });
            }}
          />
          <Input.Search
            placeholder="搜索工单号/标题"
            style={{ width: 220 }}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onSearch={(v) => {
              setPage(1);
              void load(1, { keyword: v || undefined });
            }}
            enterButton="查询"
          />
          <Button
            type="primary"
            icon={<PlusOutlined />}
            onClick={() => setCreateOpen(true)}
          >
            新建工单
          </Button>
        </Space>
      }
    >
      {error && (
        <Alert
          type="error"
          message={error}
          action={
            <Button size="small" onClick={() => void load()}>
              重试
            </Button>
          }
          style={{ marginBottom: 16 }}
        />
      )}
      <Table<PortalTicketView>
        rowKey="id"
        loading={loading}
        columns={columns}
        dataSource={rows}
        locale={{ emptyText: error ? ' ' : '暂无工单，点右上角「新建工单」提交诉求' }}
        pagination={{
          current: page,
          pageSize,
          total,
          showSizeChanger: false,
          onChange: (p) => setPage(p),
        }}
      />
      <Modal
        title="新建工单"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => void onCreate()}
        confirmLoading={submitting}
        okText="提交"
        cancelText="取消"
        destroyOnClose
      >
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item
            name="title"
            label="标题"
            rules={[{ required: true, message: '请输入工单标题' }]}
          >
            <Input placeholder="请输入工单标题" maxLength={200} />
          </Form.Item>
          <Form.Item name="ticketType" label="类型" initialValue="INQUIRY">
            <Select
              options={Object.entries(TICKET_TYPE_LABEL).map(([value, label]) => ({
                value,
                label,
              }))}
            />
          </Form.Item>
          <Form.Item name="priority" label="优先级" initialValue="NORMAL">
            <Select
              options={Object.entries(TICKET_PRIORITY_LABEL).map(([value, label]) => ({
                value,
                label,
              }))}
            />
          </Form.Item>
          <Form.Item name="description" label="问题描述">
            <Input.TextArea rows={4} placeholder="请描述问题（可留空）" maxLength={2000} />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
}
