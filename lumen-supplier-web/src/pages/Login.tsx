import { useState } from 'react';
import { Button, Card, Form, Input, Typography, message } from 'antd';
import { useNavigate } from 'react-router-dom';
import { supplierAuthService } from '../services/supplierService';
import { useAuthStore } from '../store/authStore';

/** 4.48 供应商登录：单供应商直达，多供应商跳 /select-supplier. */
export default function Login() {
  const [loading, setLoading] = useState(false);
  const navigate = useNavigate();
  const setLogin = useAuthStore((s) => s.setLogin);

  const onFinish = async (values: { username: string; password: string }) => {
    setLoading(true);
    try {
      const res = await supplierAuthService.login(values);
      if (res.token && res.activeSupplierId != null) {
        setLogin({
          token: res.token,
          userId: res.userId,
          username: res.username,
          realName: res.realName,
          activeSupplierId: res.activeSupplierId,
        });
        navigate('/contracts', { replace: true });
      } else if (res.choices && res.choices.length > 0) {
        sessionStorage.setItem('supplier-choices', JSON.stringify(res.choices));
        sessionStorage.setItem('supplier-login-user', JSON.stringify({
          userId: res.userId, username: res.username, realName: res.realName,
        }));
        navigate('/select-supplier', { replace: true });
      } else {
        message.error('账号未绑定供应商');
      }
    } catch {
      message.error('用户名或密码错误');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Card title="供应商门户登录" style={{ maxWidth: 420, margin: '80px auto' }}>
      <Form onFinish={onFinish} layout="vertical">
        <Form.Item name="username" label="用户名" rules={[{ required: true }]}>
          <Input placeholder="用户名" />
        </Form.Item>
        <Form.Item name="password" label="密码" rules={[{ required: true }]}>
          <Input.Password placeholder="密码" />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={loading} block>登录</Button>
      </Form>
      <Typography.Text type="secondary" style={{ display: 'block', marginTop: 16 }}>
        本门户仅供供应商查看合同、订单与应付对账。
      </Typography.Text>
    </Card>
  );
}
