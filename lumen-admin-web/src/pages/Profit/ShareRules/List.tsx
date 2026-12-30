/**
 * Lumen Admin — 分润规则列表（Iteration 4.56）.
 *
 * 对应后端 `/api/v1/profit/share-rules`（GET 分页 / POST 新建 / POST {id}/disable 停用）：
 * 规则按合作方（SALES 销售 / CARRIER 承运商）配置分润比例，同一合作方同时只能有一条 ACTIVE；
 * 核算时匹配规则的比例合计不得超过 100%。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Form, Input, InputNumber, Modal, Select, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { PROFIT_PERMS, profitService } from '@/services/profit/profit';
import type { CreateShareRuleRequest, ShareRuleVO } from '@/services/profit/profit';

export const PARTNER_TYPE_LABEL: Record<string, string> = {
  SALES: '销售',
  CARRIER: '承运商',
};

export const RULE_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  ACTIVE: { text: '生效', color: 'green' },
  DISABLED: { text: '已停用', color: 'default' },
};

const PARTNER_TYPE_OPTIONS = Object.entries(PARTNER_TYPE_LABEL).map(([value, label]) => ({
  value,
  label,
}));

const STATUS_OPTIONS = Object.entries(RULE_STATUS_LABEL).map(([value, { text }]) => ({
  value,
  label: text,
}));

/** 比例显示为百分比（0.1 → 10.00%）. */
export function formatShareRate(rate: number | string | null | undefined): string {
  const n = Number(rate);
  if (!Number.isFinite(n)) {
    return '—';
  }
  return `${(n * 100).toFixed(2)}%`;
}

interface RuleFormValues {
  ruleName: string;
  partnerType: string;
  partnerId: number;
  shareRate: number;
  remark?: string;
}

export default function ProfitShareRulesPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<RuleFormValues>();

  const submitCreate = async () => {
    const values = await form.validateFields();
    const payload: CreateShareRuleRequest = {
      ruleName: values.ruleName.trim(),
      partnerType: values.partnerType,
      partnerId: Number(values.partnerId),
      shareRate: Number(values.shareRate),
    };
    const remark = values.remark?.trim();
    if (remark) {
      payload.remark = remark;
    }
    setSaving(true);
    try {
      await profitService.createShareRule(payload);
      message.success('分润规则已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const doDisable = async (id: number) => {
    try {
      await profitService.disableShareRule(id);
      message.success('规则已停用');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const columns: ProColumns<ShareRuleVO>[] = [
    { title: '规则名称', dataIndex: 'ruleName', width: 190 },
    {
      title: '合作方类型',
      dataIndex: 'partnerType',
      width: 120,
      valueType: 'select',
      fieldProps: { options: PARTNER_TYPE_OPTIONS },
      render: (_, row) => (
        <Tag>{PARTNER_TYPE_LABEL[row.partnerType] ?? row.partnerType}</Tag>
      ),
    },
    {
      title: '合作方ID',
      dataIndex: 'partnerId',
      width: 110,
      hideInSearch: true,
    },
    {
      title: '分润比例',
      dataIndex: 'shareRate',
      width: 110,
      hideInSearch: true,
      render: (_, row) => formatShareRate(row.shareRate),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      valueType: 'select',
      fieldProps: { options: STATUS_OPTIONS },
      render: (_, row) => {
        const m = RULE_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '备注', dataIndex: 'remark', width: 180, hideInSearch: true, ellipsis: true },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => {
        if (row.status === 'ACTIVE' && access.canRead(PROFIT_PERMS.ruleDisable)) {
          return [
            <Button key="disable" type="link" size="small" onClick={() => void doDisable(row.id)}>
              停用
            </Button>,
          ];
        }
        return [];
      },
    },
  ];

  return (
    <>
      <ProTable<ShareRuleVO>
        headerTitle="分润规则列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await profitService.listShareRules({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.ruleName as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
            partnerType: (params.partnerType as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools = [];
          if (access.canRead(PROFIT_PERMS.ruleCreate)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建规则
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Modal
        title="新建分润规则"
        open={createOpen}
        onOk={() => void submitCreate()}
        okText="保存"
        confirmLoading={saving}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form
          form={form}
          name="profitRuleCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ partnerType: 'CARRIER' }}
        >
          <Form.Item
            name="ruleName"
            label="规则名称"
            rules={[{ required: true, message: '请填写规则名称' }]}
          >
            <Input maxLength={64} placeholder="如：承运商年度返点" />
          </Form.Item>
          <Form.Item
            name="partnerType"
            label="合作方类型"
            rules={[{ required: true, message: '请选择合作方类型' }]}
          >
            <Select options={PARTNER_TYPE_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="partnerId"
            label="合作方ID"
            tooltip="SALES=sys_user.id；CARRIER=承运商 id"
            rules={[{ required: true, message: '请填写合作方ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item
            name="shareRate"
            label="分润比例(0-1)"
            tooltip="按毛利计算，例如 0.1 表示 10%"
            rules={[{ required: true, message: '请填写分润比例' }]}
          >
            <InputNumber min={0.000001} max={1} step={0.01} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
