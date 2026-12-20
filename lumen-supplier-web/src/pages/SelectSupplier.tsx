import { Button, Card, List, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { supplierAuthService } from '../services/supplierService';
import { useAuthStore } from '../store/authStore';
import type { SupplierChoice } from '../types/supplier';

/** 4.48 多供应商选择页. */
export default function SelectSupplier() {
  const navigate = useNavigate();
  const setLogin = useAuthStore((s) => s.setLogin);
  const choices: SupplierChoice[] = JSON.parse(sessionStorage.getItem('supplier-choices') ?? '[]');
  const loginUser = JSON.parse(sessionStorage.getItem('supplier-login-user') ?? '{}');

  const choose = async (supplierId: number) => {
    const res = await supplierAuthService.selectSupplier(loginUser.userId, supplierId);
    if (res.token) {
      setLogin({
        token: res.token,
        userId: res.userId,
        username: res.username,
        realName: res.realName,
        activeSupplierId: res.activeSupplierId,
      });
      navigate('/contracts', { replace: true });
    }
  };

  return (
    <Card title="选择供应商" style={{ maxWidth: 520, margin: '80px auto' }}>
      <Typography.Text type="secondary">该账号关联多个供应商，请选择要查看的供应商。</Typography.Text>
      <List
        style={{ marginTop: 16 }}
        dataSource={choices}
        renderItem={(c) => (
          <List.Item actions={[<Button key="go" type="link" onClick={() => choose(c.supplierId)}>进入</Button>]}>
            <List.Item.Meta title={c.name} description={c.supplierNo} />
          </List.Item>
        )}
      />
    </Card>
  );
}
