import { Button, Layout, Menu, Typography } from 'antd';
import { Outlet, useNavigate } from 'react-router-dom';
import { useAuthStore } from '../store/authStore';

const { Header, Sider, Content } = Layout;

/** 4.48 供应商门户布局：三项只读菜单 + 退出. */
export default function PortalLayout() {
  const navigate = useNavigate();
  const logout = useAuthStore((s) => s.logout);
  const username = useAuthStore((s) => s.username);
  const activeSupplierId = useAuthStore((s) => s.activeSupplierId);

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider theme="light" width={200}>
        <div style={{ padding: 16 }}>
          <Typography.Text strong>Lumen 供应商门户</Typography.Text>
        </div>
        <Menu
          mode="inline"
          defaultSelectedKeys={['/contracts']}
          items={[
            { key: '/contracts', label: '我的合同' },
            { key: '/orders', label: '我的订单' },
            { key: '/payables', label: '应付对账' },
          ]}
          onClick={({ key }) => navigate(key)}
        />
      </Sider>
      <Layout>
        <Header style={{ background: '#fff', display: 'flex', justifyContent: 'flex-end', alignItems: 'center', gap: 12 }}>
          <Typography.Text>{username}（供应商 {activeSupplierId}）</Typography.Text>
          <Button size="small" onClick={() => { logout(); navigate('/login'); }}>退出</Button>
        </Header>
        <Content style={{ padding: 24 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
