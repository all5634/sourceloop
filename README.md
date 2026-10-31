# SourceLoop

**Evidence-grounded AI research assistant** —— 面向技术学习、论文阅读与资料调研的 AI 研究助理。

采集资料 → 建立个人知识库 → 有证据支撑的问答 → 可核验的引用 → 可复现的评估。

> **状态**：M5a 完成。端到端可用（采集 → 检索 → 带引用的问答 → 评估），支持真实模型（OpenAI 兼容协议）；
> 在 6 篇语料的 24 题基线里，引用有效率 1.000、证据命中率 0.932、拒答准确率 1.000。语料规模小，数字不外推。

## 它解决什么问题

| 现状 | SourceLoop 的做法 |
| --- | --- |
| 资料散落在网页和文档里，无法统一管理 | 浏览器扩展一键采集，统一入库 |
| 回答看起来合理，但找不到支撑证据 | 每个结论绑定原文片段，引用可程序化核验 |
| 多篇资料观点冲突时无法识别 | 显式区分事实 / 推断 / 冲突 / 证据不足 |
| 换了检索策略也不知道有没有变好 | 固定测试集 + 可复现的对照实验 |

## 仓库结构

```
sourceloop/
├── extension/        # 浏览器扩展（WXT + React + TS，Chrome MV3）
├── backend/          # 后端服务（Java 21 + Spring Boot + SQLite）
├── evaluation/       # 实验与评估（Python + pandas）              [未开始]
├── docs/             # 架构、数据模型、路线图
└── README.md
```

## 快速开始（扩展）

```bash
cd extension
npm install
npm run dev      # 启动 dev server 并打开 Chrome
```

手动加载：`chrome://extensions` → 开发者模式 → 加载已解压的扩展 → `extension/.output/chrome-mv3-dev`。

```bash
npm run build    # 产出 extension/.output/chrome-mv3
npm run compile  # 类型检查
npm test         # 单元测试（vitest）
```

## 快速开始（后端）

要求 Java 21 + Maven 3.9+。

```bash
cd backend
mvn spring-boot:run      # http://127.0.0.1:8080
mvn test                 # 单元 + 集成测试（含 FTS5 检索、去重、删除）
```

数据库是 SQLite，首次启动自动建表，文件落在 `backend/data/sourceloop.db`（已 gitignore）。

```bash
curl http://127.0.0.1:8080/api/health
curl "http://127.0.0.1:8080/api/search?q=向量检索"
```

### 只跑扩展（可选）

还没起后端时，可以用假后端验证「采集 → 上传 → 去重」这条链路：

```bash
node scripts/mock-backend.mjs   # 监听 127.0.0.1:8080，数据只在内存里
```

后端在线时扩展立刻上传；离线时进队列，按 15s → 1min → 3min → 10min → 30min 退避重试，popup 里能看到「待上传」并手动重试。

### 跑评估

评估用独立数据库，不碰你的资料库：

```bash
java -jar backend/target/sourceloop-backend-0.1.0.jar --spring.profiles.active=eval
python evaluation/runner.py --api http://127.0.0.1:8080
```

结果在 `evaluation/results/<时间戳>/`（`run.json` 明细 + `report.md` 摘要）。指标定义与已知局限见
[evaluation/README.md](evaluation/README.md)。

## 文档

- [架构与关键决策](docs/architecture.md)
- [数据模型](docs/schema.md)
- [开发路线图与验收标准](docs/roadmap.md)
- [评估方法与指标](evaluation/README.md)
- [失败案例集](docs/failure-cases.md)

## 技术栈

扩展：WXT 0.21 · React 19 · TypeScript 5.9
后端：Java 21 · Spring Boot 3.5 · SQLite + FTS5 · jieba
实验：Python 3.13 · pandas · matplotlib

## 许可

待定（计划 Apache-2.0）。
