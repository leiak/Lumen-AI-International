/**
 * Lumen Admin — 异常详情（Iteration 4.23, T4）.
 *
 * 按钮矩阵按 V49 的 EXCEPTION 状态机逐格渲染（规格 §3.2）：
 *   PENDING              → 受理指派（exception:assign，填处理人 ID）
 *   PROCESSING           → 升级（exception:escalate，填原因）/ 转工单（assign，填工单号）/ 解决（exception:resolve，填方案）
 *   ESCALATED            → 同 PROCESSING（V49 允许继续升级）
 *   RESOLVED             → 关闭（exception:close）
 *   CLOSED               → 重开（exception:reopen，填原因）
 *   TICKETED / REOPENED  → 终态，无出边（不臆造动作）
 *
 * 前端只做按钮可见性，迁移合法性由后端状态机判定。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Space, Spin, Tag } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { exceptionService } from '@/services/tracking/exception';
import type { ExceptionView } from '@/services/tracking/exception';
import {
  EXCEPTION_STATUS_LABEL,
  EXCEPTION_TYPE_LABEL,
  RESPONSIBLE_PARTY_LABEL,
  SEVERITY_LABEL,
} from '@/pages/Tracking/Exception/List';

type ReasonKind = 'ESCALATE' | 'TICKET' | 'RESOLVE' | 'REOPEN';

const REASON_META: Record<ReasonKind, { title: string; label: string; ok: string }> = {
  ESCALATE: { title: '升级异常', label: '升级原因', ok: '已升级' },
  TICKET: { title: '转工单', label: '工单号', ok: '已转工单' },
  RESOLVE: { title: '解决异常', label: '解决方案', ok: '已标记解决' },
  REOPEN: { title: '重开异常', label: '重开原因', ok: '已重开' },
};

const ACTIONABLE = ['PROCESSING', 'ESCALATED'];

export default function ExceptionDetailPage() {
  const { id } = useParams();
  const exceptionId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<ExceptionView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [assignOpen, setAssignOpen] = useState(false);
  const [reasonKind, setReasonKind] = useState<ReasonKind | null>(null);
  const [assignForm] = Form.useForm();
  const [reasonForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(exceptionId)) return;
    setLoading(true);
    try {
      setData(await exceptionService.get(exceptionId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [exceptionId]);

  useEffect(() => {
    void load();
  }, [load]);

  const run = async (fn: () => Promise<unknown>, okText: string) => {
    setBusy(true);
    try {
      await fn();
      message.success(okText);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const submitAssign = async () => {
    const values = await assignForm.validateFields();
    await run(() => exceptionService.assign(exceptionId, Number(values.assignee)), '已受理并指派');
    setAssignOpen(false);
    assignForm.resetFields();
  };

  const submitReason = async () => {
    if (!reasonKind) return;
    const values = await reasonForm.validateFields();
    const text = String(values.text);
    const fn =
      reasonKind === 'ESCALATE'
        ? () => exceptionService.escalate(exceptionId, text)
        : reasonKind === 'TICKET'
          ? () => exceptionService.ticket(exceptionId, text)
          : reasonKind === 'RESOLVE'
            ? () => exceptionService.resolve(exceptionId, text)
            : () => exceptionService.reopen(exceptionId, text);
    await run(fn, REASON_META[reasonKind].ok);
    setReasonKind(null);
    reasonForm.resetFields();
  };

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.status ?? '';
  const statusMeta = EXCEPTION_STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const severityMeta =
    SEVERITY_LABEL[data?.severity ?? ''] ?? { text: data?.severity ?? '—', color: 'default' };

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/tracking/exceptions')}>返回列表</Button>
        {status === 'PENDING' && access.canRead('exception:assign') && (
          <Button type="primary" onClick={() => setAssignOpen(true)}>
            受理指派
          </Button>
        )}
        {ACTIONABLE.includes(status) && access.canRead('exception:escalate') && (
          <Button danger onClick={() => setReasonKind('ESCALATE')}>
            升级
          </Button>
        )}
        {ACTIONABLE.includes(status) && access.canRead('exception:assign') && (
          <Button onClick={() => setReasonKind('TICKET')}>转工单</Button>
        )}
        {ACTIONABLE.includes(status) && access.canRead('exception:resolve') && (
          <Button type="primary" onClick={() => setReasonKind('RESOLVE')}>
            解决
          </Button>
        )}
        {status === 'RESOLVED' && access.canRead('exception:close') && (
          <Button
            loading={busy}
            onClick={() => void run(() => exceptionService.close(exceptionId), '已关闭')}
          >
            关闭
          </Button>
        )}
        {status === 'CLOSED' && access.canRead('exception:reopen') && (
          <Button onClick={() => setReasonKind('REOPEN')}>重开</Button>
        )}
      </Space>

      <Descriptions title="异常事件" bordered column={3} size="small">
        <Descriptions.Item label="异常号">{data?.exceptionNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="等级">
          <Tag color={severityMeta.color}>{severityMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="类型">
          {EXCEPTION_TYPE_LABEL[data?.exceptionType ?? ''] ?? (data?.exceptionType ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="责任方">
          {RESPONSIBLE_PARTY_LABEL[data?.responsibleParty ?? ''] ??
            (data?.responsibleParty ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="升级层级">L{data?.escalatedLevel ?? 0}</Descriptions.Item>
        <Descriptions.Item label="处理人 ID">{data?.assignee ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="异常描述" span={3}>
          {data?.description ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="根因" span={3}>
          {data?.rootCause ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="解决方案" span={3}>
          {data?.solution ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="首次响应时限">{data?.slaFirstResponseAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="首次响应时间">{data?.firstRespondedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="解决时限">{data?.slaResolveAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="解决时间">{data?.resolvedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="关闭时间">{data?.closedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="重开时间">{data?.reopenedAt ?? '—'}</Descriptions.Item>
      </Descriptions>

      <Modal
        title="受理并指派"
        open={assignOpen}
        onCancel={() => setAssignOpen(false)}
        onOk={() => void submitAssign()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={assignForm} name="exceptionAssign" layout="vertical" preserve={false}>
          <Form.Item
            name="assignee"
            label="处理人 ID"
            rules={[{ required: true, message: '请填写处理人 ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title={reasonKind ? REASON_META[reasonKind].title : ''}
        open={reasonKind !== null}
        onCancel={() => setReasonKind(null)}
        onOk={() => void submitReason()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={reasonForm} name="exceptionReason" layout="vertical" preserve={false}>
          <Form.Item
            name="text"
            label={reasonKind ? REASON_META[reasonKind].label : '内容'}
            rules={[{ required: true, message: '请填写内容' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
