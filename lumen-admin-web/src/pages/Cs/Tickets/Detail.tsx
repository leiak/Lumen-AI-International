/**
 * Lumen Admin — 客服工单详情（Iteration 4.61）.
 *
 * 对应后端 `/api/v1/cs/tickets/{id}` 与 9 个动作端点（assign/start/resolve/close/cancel/
 * escalate/rate/comment）。动作按「状态 + 权限」显示：
 *   NEW: 分派/取消/升级/备注；ASSIGNED: 改派/开始处理/取消/升级/备注；
 *   IN_PROGRESS: 改派/解决/取消/升级/备注；RESOLVED: 满意度回访/关闭/备注；
 *   CLOSED: 满意度回访（未评价时）/备注；CANCELLED: 无。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Result, Select, Space, Spin, Tag, Timeline } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import {
  TICKET_ACTION_LABEL,
  TICKET_PERMS,
  TICKET_PRIORITY_LABEL,
  TICKET_SOURCE_LABEL,
  TICKET_STATUS_COLOR,
  TICKET_STATUS_LABEL,
  TICKET_TYPE_LABEL,
  ticketService,
} from '@/services/cs/ticket';
import type { CrmTicketAssignee, CrmTicketView } from '@/services/cs/ticket';

type ModalKind = 'assign' | 'resolve' | 'cancel' | 'escalate' | 'rate' | 'comment';

const MODAL_TITLE: Record<ModalKind, string> = {
  assign: '分派工单',
  resolve: '解决工单',
  cancel: '取消工单',
  escalate: '升级工单',
  rate: '满意度回访',
  comment: '添加备注',
};

const OPEN_STATUSES = ['NEW', 'ASSIGNED', 'IN_PROGRESS'];

const PRIORITY_COLOR: Record<string, string> = {
  LOW: 'default',
  NORMAL: 'blue',
  HIGH: 'orange',
  URGENT: 'red',
};

export default function CsTicketDetail() {
  const params = useParams<{ id: string }>();
  const ticketId = Number(params.id);
  const access = useAccess();
  const navigate = useNavigate();
  const { message } = App.useApp();

  const [detail, setDetail] = useState<CrmTicketView | null>(null);
  const [loading, setLoading] = useState(true);
  const [modal, setModal] = useState<ModalKind | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [assignees, setAssignees] = useState<CrmTicketAssignee[]>([]);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(ticketId)) return;
    setLoading(true);
    try {
      const d = await ticketService.detail(ticketId);
      setDetail(d);
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [ticketId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!access.canRead(TICKET_PERMS.view)) {
    return (
      <Result
        status="403"
        title="无权访问"
        subTitle={`当前账号缺少 ${TICKET_PERMS.view} 权限`}
      />
    );
  }

  if (loading && !detail) {
    return <Spin />;
  }
  if (!detail) {
    return <Result status="404" title="工单不存在" />;
  }

  const status = detail.status;
  const level = detail.escalationLevel ?? 0;

  const openModal = async (kind: ModalKind) => {
    form.resetFields();
    setModal(kind);
    if (kind === 'assign' && assignees.length === 0) {
      try {
        setAssignees(await ticketService.assignees());
      } catch {
        /* 拦截器已提示 */
      }
    }
  };

  const runAction = async (fn: () => Promise<unknown>) => {
    try {
      await fn();
      message.success('操作成功');
      await load();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const handleOk = async () => {
    if (!modal) return;
    let values: Record<string, unknown>;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    setSubmitting(true);
    try {
      switch (modal) {
        case 'assign':
          await ticketService.assign(ticketId, values.assigneeId as number);
          break;
        case 'resolve':
          await ticketService.resolve(ticketId, values.resolution as string);
          break;
        case 'cancel':
          await ticketService.cancel(ticketId, values.reason as string);
          break;
        case 'escalate':
          await ticketService.escalate(ticketId, values.reason as string);
          break;
        case 'rate':
          await ticketService.rate(
            ticketId,
            values.rating as number,
            values.comment as string | undefined,
          );
          break;
        case 'comment':
          await ticketService.comment(ticketId, values.content as string);
          break;
      }
      message.success('操作成功');
      setModal(null);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSubmitting(false);
    }
  };

  const actions = (
    <Space wrap>
      {OPEN_STATUSES.includes(status) && access.canRead(TICKET_PERMS.assign) && (
        <Button type="primary" onClick={() => void openModal('assign')}>
          {status === 'NEW' ? '分派' : '改派'}
        </Button>
      )}
      {status === 'ASSIGNED' && access.canRead(TICKET_PERMS.handle) && (
        <Button type="primary" onClick={() => void runAction(() => ticketService.start(ticketId))}>
          开始处理
        </Button>
      )}
      {status === 'IN_PROGRESS' && access.canRead(TICKET_PERMS.handle) && (
        <Button type="primary" onClick={() => void openModal('resolve')}>
          解决
        </Button>
      )}
      {status === 'RESOLVED' && access.canRead(TICKET_PERMS.close) && (
        <Button type="primary" onClick={() => void runAction(() => ticketService.close(ticketId))}>
          关闭工单
        </Button>
      )}
      {OPEN_STATUSES.includes(status) && access.canRead(TICKET_PERMS.escalate) && level < 3 && (
        <Button danger onClick={() => void openModal('escalate')}>
          升级
        </Button>
      )}
      {OPEN_STATUSES.includes(status) && access.canRead(TICKET_PERMS.handle) && (
        <Button danger onClick={() => void openModal('cancel')}>
          取消工单
        </Button>
      )}
      {(status === 'RESOLVED' || status === 'CLOSED') &&
        access.canRead(TICKET_PERMS.rate) &&
        !detail.ratedAt && (
          <Button onClick={() => void openModal('rate')}>满意度回访</Button>
        )}
      {status !== 'CANCELLED' && access.canRead(TICKET_PERMS.handle) && (
        <Button onClick={() => void openModal('comment')}>添加备注</Button>
      )}
    </Space>
  );

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => navigate('/cs/tickets')}>返回列表</Button>
        <h2 style={{ margin: 0 }}>{detail.ticketNo}</h2>
        <Tag color={TICKET_STATUS_COLOR[status] ?? 'default'}>
          {TICKET_STATUS_LABEL[status] ?? status}
        </Tag>
        {detail.escalated && <Tag color="red">已升级 L{level}</Tag>}
      </Space>

      <div style={{ marginBottom: 16 }}>{actions}</div>

      <Descriptions bordered size="small" column={3} style={{ marginBottom: 24 }}>
        <Descriptions.Item label="标题" span={3}>
          {detail.title}
        </Descriptions.Item>
        <Descriptions.Item label="类型">
          {TICKET_TYPE_LABEL[detail.ticketType] ?? detail.ticketType}
        </Descriptions.Item>
        <Descriptions.Item label="来源">
          {TICKET_SOURCE_LABEL[detail.source] ?? detail.source}
        </Descriptions.Item>
        <Descriptions.Item label="优先级">
          <Tag color={PRIORITY_COLOR[detail.priority] ?? 'default'}>
            {TICKET_PRIORITY_LABEL[detail.priority] ?? detail.priority}
          </Tag>
        </Descriptions.Item>
        <Descriptions.Item label="升级层级">{level}</Descriptions.Item>
        <Descriptions.Item label="处理人">{detail.assigneeName ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="创建人">{detail.createdByName ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="客户 ID">{detail.customerId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{detail.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="异常 ID">{detail.exceptionId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="分派时间">{detail.assignedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="开始时间">{detail.startedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="解决时间">{detail.resolvedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="关闭时间">{detail.closedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="取消时间">{detail.cancelledAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="SLA 响应时限">
          {detail.slaResponseDeadline ? (
            <Space size={4}>
              <span>{String(detail.slaResponseDeadline).slice(0, 16).replace('T', ' ')}</span>
              {detail.slaResponseBreached && <Tag color="red">响应超时</Tag>}
            </Space>
          ) : (
            '—'
          )}
        </Descriptions.Item>
        <Descriptions.Item label="SLA 解决时限">
          {detail.slaResolveDeadline ? (
            <Space size={4}>
              <span>{String(detail.slaResolveDeadline).slice(0, 16).replace('T', ' ')}</span>
              {detail.slaResolveBreached && <Tag color="red">解决超时</Tag>}
            </Space>
          ) : (
            '—'
          )}
        </Descriptions.Item>
        <Descriptions.Item label="取消原因">{detail.cancelReason ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="解决方案" span={3}>
          {detail.resolution ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="问题描述" span={3}>
          {detail.description ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="满意度评分">
          {detail.satisfactionRating != null ? `${detail.satisfactionRating} 星` : '—'}
        </Descriptions.Item>
        <Descriptions.Item label="满意度评价" span={2}>
          {detail.satisfactionComment ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="回访时间">{detail.ratedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="创建时间">{detail.createdAt ?? '—'}</Descriptions.Item>
      </Descriptions>

      <h3>处理流水</h3>
      <Timeline
        items={(detail.logs ?? []).map((l) => ({
          key: l.id,
          color: l.action === 'ESCALATE' ? 'red' : l.action === 'CLOSE' ? 'green' : 'blue',
          children: (
            <div>
              <div>
                {TICKET_ACTION_LABEL[l.action] ?? l.action} · {l.operatorName ?? '系统'}
                {l.createdAt ? ` · ${l.createdAt}` : ''}
              </div>
              {l.content && <div>{l.content}</div>}
            </div>
          ),
        }))}
      />

      <Modal
        title={modal ? MODAL_TITLE[modal] : ''}
        open={modal !== null}
        onOk={() => void handleOk()}
        onCancel={() => setModal(null)}
        confirmLoading={submitting}
        destroyOnClose
      >
        <Form form={form} layout="vertical" preserve={false}>
          {modal === 'assign' && (
            <Form.Item
              name="assigneeId"
              label="分派人"
              rules={[{ required: true, message: '请选择处理人' }]}
            >
              <Select
                placeholder="选择处理人"
                options={assignees.map((a) => ({
                  value: a.id,
                  label: `${a.displayName} (${a.username})`,
                  title: a.displayName,
                }))}
              />
            </Form.Item>
          )}
          {modal === 'resolve' && (
            <Form.Item
              name="resolution"
              label="解决方案"
              rules={[{ required: true, message: '请输入解决方案' }]}
            >
              <Input.TextArea rows={3} maxLength={1000} />
            </Form.Item>
          )}
          {modal === 'cancel' && (
            <Form.Item
              name="reason"
              label="取消原因"
              rules={[{ required: true, message: '请输入取消原因' }]}
            >
              <Input.TextArea rows={3} maxLength={500} />
            </Form.Item>
          )}
          {modal === 'escalate' && (
            <Form.Item
              name="reason"
              label="升级原因"
              rules={[{ required: true, message: '请输入升级原因' }]}
            >
              <Input.TextArea rows={3} maxLength={500} />
            </Form.Item>
          )}
          {modal === 'rate' && (
            <>
              <Form.Item
                name="rating"
                label="满意度评分"
                initialValue={5}
                rules={[{ required: true, message: '请输入满意度评分' }]}
              >
                <InputNumber min={1} max={5} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item name="comment" label="评价内容">
                <Input.TextArea rows={3} maxLength={500} />
              </Form.Item>
            </>
          )}
          {modal === 'comment' && (
            <Form.Item
              name="content"
              label="备注内容"
              rules={[{ required: true, message: '请输入备注内容' }]}
            >
              <Input.TextArea rows={3} maxLength={1000} />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </div>
  );
}
