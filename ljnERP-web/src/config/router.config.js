// 门店仅使用登录及工作台。旧模块不再由通用动态菜单装载。
export const asyncRouterMap = []
export const constantRouterMap = [
  { path: '/user/login', name: 'login', component: () => import('@/views/user/Login') },
  { path: '/dashboard/analysis', name: 'analysis', component: () => import('@/views/shop/Store') },
  { path: '*', redirect: '/dashboard/analysis' }
]
