# 电脑库存管理 · 新手部署指南

这是一套面向电脑门店的库存管理程序（ljnERP（基于开源 ERP 项目改造）），单店、单仓、电脑端使用。照着下面步骤从零装一遍，大约 30–60 分钟可以跑起来。

> 适合谁看：没用过 Java、第一次部署项目的新手。每一步都给出要执行的命令和预期结果，遇到报错先看最后的「常见问题」。

---

## 一、部署前先准备好这些

| 软件 | 版本要求 | 用途 | 检查是否装好的命令 |
| --- | --- | --- | --- |
| JDK | 1.8 | 运行后端 | `java -version` |
| Maven | 3.3.9 及以上 | 编译、启动后端 | `mvn -v` |
| MySQL | 8.0（建议 8.0.24） | 存业务数据 | `mysql --version` |
| Redis | 6.2（建议 6.2.1） | 存登录会话 | `redis-server --version` |
| Node.js | 20（建议 20.17.0） | 运行、打包前端 | `node -v`、`npm -v` |

还需要：一个可用的 MySQL 账号（有建库、建表权限）、一个空闲的 Redis 实例，以及本项目的源码目录（下文以 `F:\jw\y_erp` 为例）。

> 建议把 MySQL、Redis、后端、前端都装在同一台电脑上，并保持系统时区和数据库时区一致，避免单据日期对不上。

---

## 二、第一步：准备数据库

### 1. 新建一个空库

用 MySQL 客户端登录后执行：

```sql
CREATE DATABASE y_erp DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
```

数据库名必须是 `y_erp`（如果改了名字，后面要同步改连接地址）。

### 2. 按顺序执行两份 SQL 脚本

脚本在 `ljnERP-boot\docs` 目录，**必须按下面顺序各执行一次**：

1. `ljnERP-boot\docs\jsh_erp.sql` —— 上游建库脚本，创建基础表并写入初始数据。
2. `ljnERP-boot\docs\shop.sql` —— 门店版扩展脚本，补充门店字段并预置散客。

在命令行中可以这样导入（把用户名换成你自己的）：

```powershell
mysql -u root -p y_erp < F:\jw\y_erp\ljnERP-boot\docs\jsh_erp.sql
mysql -u root -p y_erp < F:\jw\y_erp\ljnERP-boot\docs\shop.sql
```

> **重要警告**：`jsh_erp.sql` 里包含删表语句，只能在新买的空库 `y_erp` 上执行。**绝对不要**在已有业务数据的数据库上运行，否则旧数据会被清空。

### 3. 建一个专用数据库账号

不要直接用 root 跑系统，建议单独建个账号：

```sql
CREATE USER 'y_erp'@'localhost' IDENTIFIED BY '换成你的强密码';
GRANT ALL PRIVILEGES ON y_erp.* TO 'y_erp'@'localhost';
FLUSH PRIVILEGES;
```

记下这个账号和密码，下一步要用。

---

## 三、第二步：启动后端

后端目录：`F:\jw\y_erp\ljnERP-boot`，默认端口 **9999**，服务路径 `/ljnERP-boot`。

### 1. 设置连接参数（用环境变量，不要改代码）

在 PowerShell 窗口中设置（当前窗口有效，关掉窗口需重设）：

```powershell
$env:SHOP_DB_USER = "y_erp"
$env:SHOP_DB_PASSWORD = "上一步设置的数据库密码"
$env:SHOP_REDIS_PASSWORD = "Redis 密码，没有就留空"
```

如果 MySQL 或 Redis 不在本机，或者端口不是默认的 3306 / 6379，再额外设置：

```powershell
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://数据库IP:3306/y_erp?useUnicode=true&characterEncoding=utf8&useCursorFetch=true&defaultFetchSize=500&allowMultiQueries=true&rewriteBatchedStatements=true&useSSL=false"
$env:SPRING_REDIS_HOST = "Redis 的 IP"
```

Windows 上如果启动时报临时目录不可写，可以指定一个可写目录：

```powershell
$env:SERVER_TOMCAT_BASEDIR = "D:\tmp\tomcat"
```

### 2. 启动

```powershell
cd F:\jw\y_erp\ljnERP-boot
mvn spring-boot:run
```

看到日志里出现 `Started ... in xxx seconds` 且没有报错，就说明后端起来了。**这个窗口不要关**，关了服务就停了。

浏览器访问 `http://localhost:9999/ljnERP-boot` 有返回（哪怕是报错页）也说明端口已通。

> 如果看到 `Access denied for user`，检查 `SHOP_DB_USER` / `SHOP_DB_PASSWORD` 是否设置成功；如果看到 Redis 连接失败，检查 Redis 是否已启动、密码是否正确。

---

## 四、第三步：启动前端

前端目录：`F:\jw\y_erp\ljnERP-web`，默认端口 **3000**。

### 1. 安装依赖（只需第一次执行）

```powershell
cd F:\jw\y_erp\ljnERP-web
npm install --legacy-peer-deps
```

> 必须带 `--legacy-peer-deps`，否则依赖会因版本冲突装不上。

### 2. 启动开发服务

新版 Node 下老版 Webpack 会报 `ERR_OSSL_EVP_UNSUPPORTED`，先设置这一行：

```powershell
$env:NODE_OPTIONS = "--openssl-legacy-provider"
npm run serve
```

看到 `Local: http://localhost:3000/` 后，用浏览器打开这个地址即可。这个窗口同样不要关闭。

### 3. 生产环境打包（正式部署时用）

```powershell
$env:NODE_OPTIONS = "--openssl-legacy-provider"
npm run build
```

打包产物在 `ljnERP-web\dist` 目录，把它交给 Nginx 托管即可（见下一节）。

---

## 五、第四步：首次登录和初始化

1. 打开 `http://localhost:3000`，进入登录页。
2. 用默认租户主账号登录：账号 `jsh`，密码 `123456`（这是店主账号，默认用户 ID 和租户 ID 均为 63）。
3. 登录后进入门店首页（经营概览）。
4. 先到左下角「工具 → 系统设置」里做三件事：
   - **修改默认密码**（必做）；
   - 设置**店名**；
   - 设置**打印页脚**。
5. 然后到「档案 → 商品管理」建商品，就可以开始录采购、销售等单据了。

> **安全提醒**：默认口令 `jsh / 123456` 人人知道，改密码之前不要把服务开放到公网。

### 关于历史库存

门店版不迁移上游旧 ERP 的历史库存，也不和旧系统的通用写接口混用。录入旧库存请走「期初」导入：先导出商品拿到商品编号，再按期初模板填数量和实际成本（整机主码必填，第二码可选）。期初不计入采购额。

---

## 六、第五步：正式上线（Nginx + 备份）

### 1. Nginx 反向代理

把前端 `dist` 目录作为站点根目录，规则只有两条：

- 路径以 `/ljnERP-boot` 开头的请求，转发到后端 `http://127.0.0.1:9999`；
- 其余前端路由，全部回退到 `index.html`（保证刷新页面不 404）。

参考配置：

```nginx
server {
    listen 80;
    server_name 你的域名或IP;

    root /path/to/ljnERP-web/dist;
    index index.html;

    location /ljnERP-boot/ {
        proxy_pass http://127.0.0.1:9999;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }

    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

### 2. 配置网页下载备份（可选）

网页上的「下载最近备份」按钮不会自己执行数据库命令。需要部署人员在服务器上先为本店生成一份 MySQL 备份（`.sql` 或 `.sql.gz`），然后设置环境变量指向这个文件的绝对路径：

```powershell
$env:SHOP_BACKUP_FILE = "D:\backup\y_erp_20261224.sql"
```

重启后端后，系统设置里的下载按钮才可用；未配置时按钮是灰的。

---

## 七、常见问题

| 现象 | 可能原因 | 解决办法 |
| --- | --- | --- |
| 后端启动报 `Access denied for user` | 数据库账号密码不对，或环境变量没生效 | 在**同一个** PowerShell 窗口里重新设置 `SHOP_DB_USER`、`SHOP_DB_PASSWORD` 后再启动 |
| 后端启动报 Redis 连接异常 | Redis 没启动、端口不对或密码错 | 确认 Redis 在运行，检查 `SHOP_REDIS_PASSWORD`、`SPRING_REDIS_HOST` |
| 页面打开空白或接口 404 | 前端代理没指向后端，或 Nginx 没配 `/ljnERP-boot` 转发 | 开发时确认后端 9999 已启动；上线时检查 Nginx 的 `location /ljnERP-boot/` |
| `npm run serve` 报 `ERR_OSSL_EVP_UNSUPPORTED` | Node 版本较新、旧 Webpack 不兼容 | 先执行 `$env:NODE_OPTIONS = "--openssl-legacy-provider"` |
| `npm install` 依赖冲突报错 | 缺少参数 | 使用 `npm install --legacy-peer-deps` |
| 登录提示账号或密码错误 | 没执行 `shop.sql`，或用了旧库 | 确认在空库 `y_erp` 上按顺序执行了 `jsh_erp.sql` 和 `shop.sql` |
| 页面数据加载失败 | 数据库、服务、登录状态异常或缺少门店脚本 | 先点「刷新」；仍失败则检查后端日志和数据库脚本 |
| 单据日期差一天 | 数据库、服务、门店电脑时区不一致 | 统一三者的时区设置 |

---

## 八、目录说明（想改代码时看）

| 路径 | 说明 |
| --- | --- |
| `ljnERP-boot\src\main\java\com\ljn\erp\shop` | 门店后端：库存、结算、单据逻辑；接口统一在 `/shop` 下 |
| `ljnERP-boot\src\main\resources\application.yml` | 后端配置：端口、数据库地址、上传路径等 |
| `ljnERP-boot\docs` | 建库脚本 `jsh_erp.sql`、门店扩展 `shop.sql` |
| `ljnERP-web\src\views\shop` | 门店前端页面（Vue 2 + Ant Design Vue） |
| `docs\门店版启动.md` | 部署要点速查 |
| `docs\电脑门店进销存-模块改造清单.md` | 门店版功能范围和核对点清单 |

## 九、技术栈

- 后端：Spring Boot 2.0.0、MyBatis 1.3.2、JDK 1.8、Maven 3.3.9
- 前端：Vue 2.7.16、Ant Design Vue 1.5.2、Node 20
- 存储：MySQL 8.0、Redis 6.2
- 部署：Nginx 反向代理，支持 Windows / Linux

## 十、开源说明

本项目基于管伊佳 ERP 改造，遵循 Apache-2.0 协议，可用于商业用途。