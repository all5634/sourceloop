# SourceLoop

**Evidence-grounded AI research assistant** · 面向中文技术资料的 AI 研究助理

[![license](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)
[![java](https://img.shields.io/badge/Java-21-orange)](backend)
[![node](https://img.shields.io/badge/Node-22-green)](extension)
[![status](https://img.shields.io/badge/status-experimental-yellow)](#已知局限)

> 装一个浏览器扩展，把网页存进本地知识库；提问时它**只依据这些资料**回答，
> 每句结论都带一条**可以被程序核验**的原文引用。核验不过的引用会标出来，而不是悄悄丢掉。

## 它解决什么问题

| 现状 | SourceLoop 的做法 |
| --- | --- |
| 资料散落在网页和文档里，无法统一管理 | 扩展一键采集 → 本地 SQLite 知识库 |
| 回答看起来合理，但找不到支撑证据 | 结论逐句绑定原文片段，引用做子串核验 |
| 多篇资料观点冲突时无法识别 | 语料里预置冲突，评估单独统计 conflict 类 |
| 换了检索策略也不知道有没有变好 | 固定数据集 + 可复现的对照实验，结果入仓 |

## 三个设计取向

1. **引用可核验，不靠模型自评。** 模型必须逐字复制原文作为引文，后端做 NFKC + 空白归一化后的子串比对。
   确定性、可复现、零成本。核验只能证明"这句话来自原文"，不能证明"它支持这个结论" —— 这个区别写进了文档。
2. **评估跑在独立数据库上。** 个人收藏会污染指标，所以评估用 `eval` profile 的独立 SQLite 文件；
   runner 发现库里混入语料之外的文档会**直接拒绝出数**。
3. **检索可替换。** `Retriever` 接口 + `fts` 实现。向量与混合检索是接口后面的选项，不是重写。

## 快速开始

### 不需要 API key

后端默认使用**确定性假模型**：它按固定规则从检索到的片段里摘取完整句子作为引用。
整条链路（检索 → 提示词 → 解析 → 核验 → 落库）都能跑通，你可以先看清交互，再决定接哪个模型。

```bash
# 后端（Java 21 + Maven 3.9+）
cd backend
mvn spring-boot:run          # http://127.0.0.1:8080

# 扩展（Node 22）
cd extension
npm install
npm run dev                  # 自动打开装好扩展的 Chrome
```

然后在任意技术文档页点扩展图标 →「保存到资料库」，再点「研究面板 →」提问。

### 接真实模型

任何 OpenAI 兼容接口（DeepSeek / Kimi / 通义 / OpenAI）都行，只改配置：

```bash
cd backend
cp .env.example .env         # .env 已 gitignore
# 填入 sourceloop.llm.provider=openai-compatible 与 api-key
mvn spring-boot:run
```

`/api/health` 会返回当前模型名，一眼能看出跑的是真模型还是桩：

```json
{"status":"ok","documents":16,"model":"deepseek-chat","chunkTarget":500,"chunkMax":900,"temperature":0.0}
```

## 仓库结构

```
sourceloop/
├── extension/        # 浏览器扩展：WXT + React + TS（Chrome MV3）
├── backend/          # 后端：Java 21 + Spring Boot + SQLite/FTS5 + jieba
├── evaluation/       # 数据集、评估 runner、实验结果
├── docs/             # 架构、数据模型、路线图、失败案例
└── scripts/          # 开发用假后端
```

## 评估与实验

固定语料（16 篇中文技术文档）+ 40 道标注题（黄金证据用**引文**标注，换切分方式后仍然有效）。

```bash
java -jar backend/target/sourceloop-backend-0.1.0.jar --spring.profiles.active=eval
python evaluation/runner.py --api http://127.0.0.1:8080     # 只用标准库
```

三组已完成的对照实验（记录在 [evaluation/experiments/](evaluation/experiments/)）：

| 实验 | 结果 | 说明 |
| --- | --- | --- |
| 分块大小 500 vs 900 vs 150 | 无显著差异 | 其中一组因为语料太短**根本没触发切分**；顺带测出同配置噪声约 0.05 |
| 提问方式：术语 vs 口语 | **Recall@1 −0.158** | 说明此前的基线高估了真实表现 |
| 查询改写 | R@3 补回 1.000，R@1 仅 +0.052 | 改写补通用词会稀释排序，3 题救回、2 题搞坏 |

基线（术语版提问、16 篇语料）：Recall@3 1.000、MRR 0.943、引用有效率 1.000、拒绝回答准确率 1.000。

## 已知局限

- **语料只有 16 篇**，检索指标接近饱和，数字不能外推到真实资料库。
- **引用有效率恒为 1.000** 是因为模型愿意逐字抄写；这个指标在"肯抄"的前提下区分度很低，
  真正有信息量的是证据命中率。
- **中文检索目前只有关键词（FTS5 + BM25）**，没有向量检索，也没有混合检索。
- **口语化提问下 Recall@1 只有 0.63**，这是当前系统最真实的短板。
- 单机单用户，无鉴权；SQLite 单写者，不适合并发写入场景。

## 文档

- [架构与关键决策](docs/architecture.md) · [数据模型](docs/schema.md) · [开发路线图](docs/roadmap.md)
- [评估方法与指标](evaluation/README.md) · [失败案例集](docs/failure-cases.md)

## License

[Apache-2.0](LICENSE)
