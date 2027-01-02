/**
 * 4.64 — 客户门户工单详情页（路由 /tickets/:id）.
 *
 * Descriptions 基本信息 + 处理流水 Timeline（进度查询）；
 * RESOLVED/CLOSED 且未评价 → 「评价服务」（满意度 1–5 + 评语，仅一次）；
 * 未取消 → 「补充说明」（COMMENT 流水）。状态变更类动作全部走管理端，门户只进不改。
 */

import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Form,
  Input,
  Modal,
  Select,
  Space,
  Spin,
  Tag,
  Timeline,
  message,
} from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import {
  TICKET_ACTION_LABEL,
  TICKET_PRIORITY_LABEL,
  TICKET_STATUS_LABEL,
  TICKET_TYPE_LABEL,
  portalTicketService,
} from '../../services/portalTicketService';
import type { PortalTicketView } from '../../services/portalTicketService';

const STATUS_COLOR: Record<string, string> = {
  NEW: 'blue',
  ASSIGNED: 'cyan',
  IN_PROGRESS: 'orange',
  RESOLVED: 'green',
  CLOSED: 'default',
  CANCELLED: 'red',
};

const RATING_OPTIONS = [
  { value: 1, label: '1 分 · 非常不满意' },
  { value: 2, label: '2 分 · 不满意' },
  { value: 3, label: '3 分 · 一般' },
  { value: 4, label: '4 分 · 满意' },
  { value: 5, label: '5 分 · 非常满意' },
];

function fmtTime(v?: string | null): string {
  return v ?? '—';
}

const TicketDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const ticketId = Number(id);
  const [ticket, setTicket] = useState<PortalTicketView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [rateOpen, setRateOpen] = useState(false);
  const [commentOpen, setCommentOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [rateForm] = Form.useForm();
  const [commentForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(ticketId) || ticketId <= 0) {
      setError('无效的工单编号');
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      setTicket(await portalTicketService.get(ticketId));
    } catch (e) {
      setError((e as { message?: string })?.message ?? '工单加载失败，请稍后重试');
    } finally {
      setLoading(false);
    }
  }, [ticketId]);

  useEffect(() => {
    void load();
  }, [load]);

  const canRate =
    ticket != null &&
    (ticket.status === 'RESOLVED' || ticket.status === 'CLOSED') &&
    ticket.satisfactionRating == null;
  const canComment = ticket != null && ticket.status !== 'CANCELLED';

  const submitRate = async () => {
    try {
      const values = await rateForm.validateFields();
      setSubmitting(true);
      await portalTicketService.rate(ticketId, values.rating, values.comment);
      message.success('评价成功，感谢您的反馈');
      setRateOpen(false);
      rateForm.resetFields();
      await load();
    } catch {
      // 校验失败保持弹窗
    } finally {
      setSubmitting(false);
    }
  };

  const submitComment = async () => {
    try {
      const values = await commentForm.validateFields();
      setSubmitting(true);
      await portalTicketService.comment(ticketId, values.content);
      message.success('补充说明已提交');
      setCommentOpen(false);
      commentForm.resetFields();
      await load();
    } catch {
      // 校验失败保持弹窗
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return (
      <Card title="工单详情">
        <Spin />
      </Card>
    );
  }

  if (error || !ticket) {
    return (
      <Card title="工单详情" extra={<Button onClick={() => navigate('/tickets')}>返回列表</Button>}>
        <Alert type="error" message={error ?? '工单不存在'} showIcon />
      </Card>
    );
  }

  return (
    <Card
      title={`工单详情 · ${ticket.ticketNo}`}
      extra={<Button onClick={() => navigate('/tickets')}>返回列表</Button>}
    >
      <Descriptions
        column={2}
        bordered
        size="small"
        items={[
          { key: 'no', label: '工单号', children: ticket.ticketNo },
          {
            key: 'status',
            label: '状态',
            children: (
              <Space>
                <Tag color={STATUS_COLOR[ticket.status ?? ''] ?? 'default'}>
                  {TICKET_STATUS_LABEL[ticket.status ?? ''] ?? ticket.status}
                </Tag>
                {ticket.escalated ? <Tag color="volcano">已升级</Tag> : null}
              </Space>
            ),
          },
          { key: 'title', label: '标题', children: ticket.title },
          {
            key: 'type',
            label: '类型',
            children: ticket.ticketType
              ? TICKET_TYPE_LABEL[ticket.ticketType] ?? ticket.ticketType
              : '—',
          },
          {
            key: 'priority',
            label: '优先级',
            children: ticket.priority
              ? TICKET_PRIORITY_LABEL[ticket.priority] ?? ticket.priority
              : '—',
          },
          { key: 'assignee', label: '处理人', children: ticket.assigneeName ?? '待分派' },
          { key: 'created', label: '创建时间', children: fmtTime(ticket.createdAt) },
          { key: 'resolved', label: '解决时间', children: fmtTime(ticket.resolvedAt) },
          {
            key: 'desc',
            label: '问题描述',
            span: 2,
            children: ticket.description ?? '—',
          },
          {
            key: 'resolution',
            label: '解决方案',
            span: 2,
            children: ticket.resolution ?? '—',
          },
          ...(ticket.status === 'CANCELLED'
            ? [{ key: 'cancel', label: '取消原因', span: 2, children: ticket.cancelReason ?? '—' }]
            : []),
          ...(ticket.satisfactionRating != null
            ? [
                {
                  key: 'rate',
                  label: '我的评价',
                  span: 2,
                  children: (
                    <Space>
                      <Tag color="gold">{ticket.satisfactionRating} 分</Tag>
                      {ticket.satisfactionComment ? ticket.satisfactionComment : null}
                      <span style={{ color: '#999' }}>{fmtTime(ticket.ratedAt)}</span>
                    </Space>
                  ),
                },
              ]
            : []),
        ]}
      />

      <div style={{ margin: '16px 0' }}>
        <Space wrap>
          {canRate && (
            <Button type="primary" onClick={() => setRateOpen(true)}>
              评价服务
            </Button>
          )}
          {canComment && <Button onClick={() => setCommentOpen(true)}>补充说明</Button>}
        </Space>
      </div>

      <Card type="inner" title="处理进度">
        <Timeline
          items={(ticket.logs ?? []).map((log) => ({
            children: (
              <>
                <div>
                  {TICKET_ACTION_LABEL[log.action ?? ''] ?? log.action}
                  {log.fromStatus && log.toStatus && log.fromStatus !== log.toStatus
                    ? `（${TICKET_STATUS_LABEL[log.fromStatus] ?? log.fromStatus} → ${
                        TICKET_STATUS_LABEL[log.toStatus] ?? log.toStatus
                      }）`
                    : null}
                </div>
                {log.content ? <div>{log.content}</div> : null}
                <div style={{ color: '#999', fontSize: 12 }}>
                  {log.operatorName ?? ''} · {fmtTime(log.createdAt)}
                </div>
              </>
            ),
          }))}
        />
      </Card>

      <Modal
        title="满意度评价"
        open={rateOpen}
        onCancel={() => setRateOpen(false)}
        onOk={() => void submitRate()}
        confirmLoading={submitting}
        okText="提交"
        cancelText="取消"
        destroyOnClose
      >
        <Form form={rateForm} layout="vertical" preserve={false}>
          <Form.Item
            name="rating"
            label="本次服务您是否满意？"
            rules={[{ required: true, message: '请选择满意度评分' }]}
          >
            <Select options={RATING_OPTIONS} placeholder="请选择 1–5 分" />
          </Form.Item>
          <Form.Item name="comment" label="评语">
            <Input.TextArea rows={3} placeholder="评语（选填）" maxLength={500} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="补充说明"
        open={commentOpen}
        onCancel={() => setCommentOpen(false)}
        onOk={() => void submitComment()}
        confirmLoading={submitting}
        okText="提交"
        cancelText="取消"
        destroyOnClose
      >
        <Form form={commentForm} layout="vertical" preserve={false}>
          <Form.Item
            name="content"
            label="补充内容"
            rules={[{ required: true, message: '请输入补充说明内容' }]}
          >
            <Input.TextArea rows={4} placeholder="请输入补充说明内容" maxLength={1000} />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
};

export default TicketDetail;
