# SourceLoop

**Evidence-grounded AI research assistant** —— 面向技术学习、论文阅读与资料调研的 AI 研究助理。

采集资料 → 建立个人知识库 → 有证据支撑的问答 → 可核验的引用 → 可复现的评估。

> **状态**：第 2 周，M1 采集中。扩展可以采集网页、离线排队、去重上传；后端与检索尚未开始。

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
├── backend/          # 后端服务（Java 21 + Spring Boot + SQLite）  [未开始]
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

### 没有后端也能试

后端要到 M2 才有。先用假后端验证「采集 → 上传 → 去重」这条链路：

```bash
node scripts/mock-backend.mjs   # 监听 127.0.0.1:8080，数据只在内存里
```

后端在线时扩展立刻上传；离线时进队列，按 15s → 1min → 3min → 10min → 30min 退避重试，popup 里能看到「待上传」并手动重试。

## 文档

- [架构与关键决策](docs/architecture.md)
- [数据模型](docs/schema.md)
- [开发路线图与验收标准](docs/roadmap.md)

## 技术栈

扩展：WXT 0.21 · React 19 · TypeScript 5.9
后端：Java 21 · Spring Boot · SQLite + FTS5 · LangChain4j
实验：Python 3.13 · pandas · matplotlib

## 许可

待定（计划 Apache-2.0）。
