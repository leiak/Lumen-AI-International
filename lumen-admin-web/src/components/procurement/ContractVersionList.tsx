/**
 * Lumen Admin — Procurement contract e-sign & versioning workbench (Iteration 4.51).
 *
 * ProTable over `GET /api/v1/procurement/contract-versions`. Actions follow the
 * `CONTRACT_VERSION` state machine seeded by V62:
 *   DRAFT     → 发起签署 / 作废
 *   SIGNING   → 登记签署 / 作废
 *   SIGNED    → 生效 / 作废
 *   ACTIVE    → 发起变更
 *   SUPERSEDED / VOID → no actions
 *
 * 签署弹窗先取服务端 SHA-256 摘要并展示，签署时回传 expectedDigest 防错版/篡改。
 * 所有写操作受 `purchase:contract_version:sign` 守卫。
 */

import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App as AntApp, Button, DatePicker, Form, Input, InputNumber, Modal, Select, Space, Tag } from 'antd';
import { useRef, useState } from 'react';
import dayjs from 'dayjs';

import { useAccess } from '@/hooks/useAccess';
import {
  contractVersionService,
  type ContractVersion,
} from '@/services/procurement/contractVersion';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  SIGNING: { text: '签署中', color: 'blue' },
  SIGNED: { text: '待生效', color: 'cyan' },
  ACTIVE: { text: '生效中', color: 'green' },
  SUPERSEDED: { text: '已替代', color: 'default' },
  VOID: { text: '已作废', color: 'red' },
};

function amountText(value: number | string | null | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

/** Page wrapper at `pages/Procurement/ContractVersion/List.tsx` re-exports this. */
export default function ContractVersionList() {
  const actionRef = useRef<ActionType>();
  const { message: antMessage } = AntApp.useApp();
  const access = useAccess();
  const canSign = access.canRead('purchase:contract_version:sign');

  // 弹窗表单字段统一加 cv 前缀，避免与 ProTable 查询表单同名 DOM id 冲突。
  const [initForm] = Form.useForm();
  const [amendForm] = Form.useForm();
  const [initOpen, setInitOpen] = useState(false);
  const [amendTarget, setAmendTarget] = useState<ContractVersion | null>(null);
  const [signTarget, setSignTarget] = useState<ContractVersion | null>(null);
  const [digest, setDigest] = useState('');
  const [signerRole, setSignerRole] = useState<'BUYER' | 'SUPPLIER'>('BUYER');
  const [signerName, setSignerName] = useState('');
  const [signatureRef, setSignatureRef] = useState('');

  const run = async (id: number, action: 'submit' | 'activate' | 'voidVersion', label: string) => {
    try {
      await contractVersionService[action](id);
      antMessage.success(`${label}成功`);
      actionRef.current?.reload();
    } catch {
      antMessage.error(`${label}失败`);
    }
  };

  const confirmInit = async () => {
    try {
      const v = await initForm.validateFields();
      await contractVersionService.init({
        supplierId: Number(v.cvSupplierId),
        contractAmount: Number(v.cvAmount),
        currencyCode: v.cvCurrency || 'CNY',
        validFrom: v.cvValidFrom.format('YYYY-MM-DD'),
        validTo: v.cvValidTo.format('YYYY-MM-DD'),
        terms: v.cvTerms?.trim() || undefined,
      });
      antMessage.success('新建合同版本成功');
      setInitOpen(false);
      initForm.resetFields();
      actionRef.current?.reload();
    } catch {
      antMessage.error('新建合同版本失败');
    }
  };

  const confirmAmend = async () => {
    if (!amendTarget) return;
    try {
      const v = await amendForm.validateFields();
      await contractVersionService.amend(amendTarget.contractId, {
        contractAmount: Number(v.cvAmendAmount),
        currencyCode: v.cvAmendCurrency || 'CNY',
        validFrom: v.cvAmendValidFrom.format('YYYY-MM-DD'),
        validTo: v.cvAmendValidTo.format('YYYY-MM-DD'),
        terms: v.cvAmendTerms?.trim() || undefined,
        changeReason: v.cvAmendReason?.trim() || undefined,
      });
      antMessage.success('发起变更成功');
      setAmendTarget(null);
      amendForm.resetFields();
      actionRef.current?.reload();
    } catch {
      antMessage.error('发起变更失败');
    }
  };

  const openSign = async (row: ContractVersion) => {
    setSignTarget(row);
    setSignerRole('BUYER');
    setSignerName('');
    setSignatureRef('');
    setDigest('');
    try {
      const res = await contractVersionService.digest(row.id);
      setDigest(res.digest);
    } catch {
      antMessage.error('获取签署摘要失败');
    }
  };

  const confirmSign = async () => {
    if (!signTarget || !digest) return;
    try {
      await contractVersionService.sign(signTarget.id, {
        signerRole,
        signerName: signerName.trim(),
        signatureRef: signatureRef.trim() || undefined,
        expectedDigest: digest,
      });
      antMessage.success('登记签署成功');
      setSignTarget(null);
      actionRef.current?.reload();
    } catch {
      antMessage.error('登记签署失败');
    }
  };

  const columns: ProColumns<ContractVersion>[] = [
    { title: '合同 ID', dataIndex: 'contractId', width: 110, valueType: 'digit' },
    { title: '版本', dataIndex: 'versionNo', width: 80, hideInSearch: true, render: (_, r) => `v${r.versionNo}` },
    {
      title: '合同金额',
      dataIndex: 'contractAmount',
      width: 120,
      hideInSearch: true,
      render: (_, r) => amountText(r.contractAmount),
    },
    { title: '币种', dataIndex: 'currencyCode', width: 80, hideInSearch: true },
    { title: '生效日', dataIndex: 'validFrom', width: 110, hideInSearch: true },
    { title: '到期日', dataIndex: 'validTo', width: 110, hideInSearch: true },
    { title: '条款', dataIndex: 'terms', hideInSearch: true, render: (_, r) => r.terms ?? '—' },
    {
      title: '变更原因',
      dataIndex: 'changeReason',
      hideInSearch: true,
      render: (_, r) => r.changeReason ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => {
        const m = STATUS_LABEL[r.status] ?? { text: r.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '签署数',
      dataIndex: 'signatureCount',
      width: 90,
      hideInSearch: true,
      render: (_, r) => `${r.signatureCount ?? 0} / 2`,
    },
    {
      title: '签署摘要',
      dataIndex: 'signingDigest',
      width: 180,
      hideInSearch: true,
      render: (_, r) => (r.signingDigest ? r.signingDigest.slice(0, 16) + '…' : '—'),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 230,
      render: (_, r) => {
        if (!canSign) return null;
        const actions: React.ReactNode[] = [];
        if (r.status === 'DRAFT') {
          actions.push(
            <Button key="submit" type="link" size="small" onClick={() => run(r.id, 'submit', '发起签署')}>
              发起签署
            </Button>,
          );
          actions.push(
            <Button key="void" type="link" size="small" danger onClick={() => run(r.id, 'voidVersion', '作废')}>
              作废
            </Button>,
          );
        }
        if (r.status === 'SIGNING') {
          actions.push(
            <Button key="sign" type="link" size="small" onClick={() => openSign(r)}>
              登记签署
            </Button>,
          );
          actions.push(
            <Button key="void" type="link" size="small" danger onClick={() => run(r.id, 'voidVersion', '作废')}>
              作废
            </Button>,
          );
        }
        if (r.status === 'SIGNED') {
          actions.push(
            <Button key="activate" type="link" size="small" onClick={() => run(r.id, 'activate', '生效')}>
              生效
            </Button>,
          );
          actions.push(
            <Button key="void" type="link" size="small" danger onClick={() => run(r.id, 'voidVersion', '作废')}>
              作废
            </Button>,
          );
        }
        if (r.status === 'ACTIVE') {
          actions.push(
            <Button
              key="amend"
              type="link"
              size="small"
              onClick={() => {
                amendForm.resetFields();
                amendForm.setFieldsValue({
                  cvAmendAmount: Number(r.contractAmount),
                  cvAmendCurrency: r.currencyCode,
                  cvAmendValidFrom: dayjs(r.validFrom),
                  cvAmendValidTo: dayjs(r.validTo),
                  cvAmendTerms: r.terms,
                });
                setAmendTarget(r);
              }}
            >
              发起变更
            </Button>,
          );
        }
        return actions.length ? <Space size={0}>{actions}</Space> : null;
      },
    },
  ];

  return (
    <>
      <ProTable<ContractVersion>
        headerTitle="采购合同版本与电子签"
        actionRef={actionRef}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        toolBarRender={() =>
          canSign
            ? [
                <Button
                  key="init"
                  type="primary"
                  onClick={() => {
                    initForm.resetFields();
                    initForm.setFieldsValue({
                      cvCurrency: 'CNY',
                      cvValidFrom: dayjs(),
                      cvValidTo: dayjs().add(1, 'year'),
                    });
                    setInitOpen(true);
                  }}
                >
                  新建合同版本
                </Button>,
              ]
            : []
        }
        request={async (params) => {
          const data = await contractVersionService.list({
            contractId: params.contractId ? Number(params.contractId) : undefined,
            status: (params.status as string) || undefined,
          });
          return { data, total: data.length, success: true };
        }}
        pagination={{ pageSize: 20 }}
      />
      <Modal
        title="新建合同与 v1 版本"
        open={initOpen}
        onOk={confirmInit}
        onCancel={() => setInitOpen(false)}
        okText="确认"
        cancelText="返回"
      >
        <Form form={initForm} layout="vertical">
          <Form.Item label="供应商 ID" name="cvSupplierId" rules={[{ required: true }]}>
            <InputNumber min={1} precision={0} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="合同金额" name="cvAmount" rules={[{ required: true }]}>
            <InputNumber min={0} precision={4} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="币种" name="cvCurrency" rules={[{ required: true }]}>
            <Input placeholder="CNY" />
          </Form.Item>
          <Form.Item label="生效日" name="cvValidFrom" rules={[{ required: true }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="到期日" name="cvValidTo" rules={[{ required: true }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="条款" name="cvTerms">
            <Input.TextArea rows={3} maxLength={2000} />
          </Form.Item>
        </Form>
      </Modal>
      <Modal
        title="发起合同变更"
        open={amendTarget != null}
        onOk={confirmAmend}
        onCancel={() => setAmendTarget(null)}
        okText="确认"
        cancelText="返回"
      >
        <Form form={amendForm} layout="vertical">
          <Form.Item label="合同金额" name="cvAmendAmount" rules={[{ required: true }]}>
            <InputNumber min={0} precision={4} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="币种" name="cvAmendCurrency" rules={[{ required: true }]}>
            <Input />
          </Form.Item>
          <Form.Item label="生效日" name="cvAmendValidFrom" rules={[{ required: true }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="到期日" name="cvAmendValidTo" rules={[{ required: true }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="条款" name="cvAmendTerms">
            <Input.TextArea rows={3} maxLength={2000} />
          </Form.Item>
          <Form.Item label="变更原因" name="cvAmendReason">
            <Input placeholder="请填写变更原因" maxLength={255} />
          </Form.Item>
        </Form>
      </Modal>
      <Modal
        title="登记电子签"
        open={signTarget != null}
        onOk={confirmSign}
        onCancel={() => setSignTarget(null)}
        okText="确认"
        cancelText="返回"
      >
        <p>待签版本摘要（SHA-256）：</p>
        <pre style={{ wordBreak: 'break-all', whiteSpace: 'pre-wrap', fontSize: 12 }}>{digest || '加载中…'}</pre>
        <div style={{ marginBottom: 12 }}>
          <span>签署角色：</span>
          <Select
            value={signerRole}
            onChange={setSignerRole}
            style={{ width: 160 }}
            options={[
              { value: 'BUYER', label: '采购方 BUYER' },
              { value: 'SUPPLIER', label: '供应商 SUPPLIER' },
            ]}
          />
        </div>
        <Input
          placeholder="签署人姓名"
          aria-label="签署人"
          value={signerName}
          onChange={(e) => setSignerName(e.target.value)}
          style={{ marginBottom: 12 }}
        />
        <Input
          placeholder="外部电子签平台流水号"
          aria-label="签署流水"
          value={signatureRef}
          onChange={(e) => setSignatureRef(e.target.value)}
        />
      </Modal>
    </>
  );
}
