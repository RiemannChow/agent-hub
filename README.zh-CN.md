# agent-hub

> 基于 **AgentScope Java 2.0 + Spring Boot WebFlux + SeekDB** 构建的对话式数据分析智能体，演示清晰的 DDD 分层架构、ReAct 编排、**A2UI** 结构化卡片，以及混合检索（向量 + 全文 + 标量）。

🇬🇧 English documentation: [README.md](README.md)

## 功能特性

- **ReAct 编排**：基于 AgentScope 2.0 的 `ReActAgent`，由单一混元（`hy4`）大模型通过腾讯云 LKEAP 的 Anthropic 兼容网关驱动。
- **A2UI（Agent-to-UI）**：工具返回带 `type` 字段的结构化 JSON（`hybrid` / `chart` / `table`），前端渲染为原生卡片（柱状图/饼图/混合检索面板），并约束大模型不在文本里重复罗列结果。
- **混合检索**：本地哈希 Embedder 的向量检索 + 全文 + 标量过滤，图书检索用 RRF（Reciprocal Rank Fusion）融合精排；对话记忆用向量近邻召回。
- **双记忆机制**：短期记忆（会话内历史）+ 长期记忆（异步 `MemoryExtractor` 抽取稳定事实，跨会话持久化并语义召回注入上下文）。
- **可切换行业人格**：仅替换 `AgentPersona` 即可服务不同领域（电商问数 / OceanBase 知识图谱问答）。
- **多 profile 配置**：`seekdb`（默认）、`mongo`、`oceanbase`。
- **认证**：手机号+验证码、微信扫码登录；会话存于 MongoDB，由 WebFilter 统一拦截。

## 整体架构

代码遵循严格的 **DDD 分层**（依赖方向始终向内，绝不反向）：

![agent-hub DDD 架构图](doc/architecture.png)

上图为依据实际包结构绘制的分层图：`presentation → application → domain ← infrastructure`，外部系统仅由基础设施层适配器访问。

### ReAct 事件流

`ReActAgent` 产出 31 种强类型事件，`AgentEventMapper` 将其收敛为 5 种领域事件，经 SSE 推送到浏览器：

`Thinking` → `ToolCalling(toolName, args)` → `ToolResult(toolName, result)` → `Token`（流式回答）→ `Completed`

### 工具集（seekdb profile）

| 工具                        | 用途                                                     |
| ------------------------- | ------------------------------------------------------ |
| `seek_sql_query`          | 在 SeekDB 执行 SELECT；两列聚合结果自动渲染为柱状图（A2UI `type: chart`）。 |
| `seek_hybrid_search`      | 对历史对话/知识库做语义混合检索。                                      |
| `seek_book_search`        | 图书混合检索（向量 + 全文 + 标量），返回 A2UI `type: hybrid` 卡片。        |
| `seek_book_count_by_year` | 按年份统计图书数量，渲染柱状/饼图（`type: chart`）。                      |
| `seek_fork_sandbox`       | 为实验性写操作 fork 一个 COW 沙箱库。                               |
| `save_memory`             | 把稳定事实写入长期记忆。                                           |

### A2UI（Agent-to-UI）

工具不把结果以 markdown 散文直接输出，而是返回一个带 `type` 字段的**类型化 JSON 信封**。浏览器将其挂载为原生卡片，而非重新解析文本，因此结果始终保持结构化，并且提示词明确要求大模型不要在正文里重复罗列这些结果。

支持的卡片类型：

| `type`   | 渲染为            | 由谁产出                                      |
| -------- | ----------------- | --------------------------------------------- |
| `chart`  | 柱状 / 饼图（纯 CSS） | `seek_sql_query`（两列聚合）、`seek_book_count_by_year` |
| `hybrid` | 混合检索面板（向量 + 全文 + 标量命中） | `seek_book_search`、`seek_hybrid_search`      |
| `table`  | Markdown / HTML 表格 | 标量查询结果                                  |

前端（`src/main/resources/static/chat.html`）通过 `isUiJson()` 识别信封，并用 `addUiBlock()` 挂载为卡片。**不依赖任何图表库**——柱状图用 `div` 高度，饼图用 CSS `conic-gradient`，完全自包含。

![A2UI 渲染卡片](doc/A2UI.png)

### 混合检索

检索融合三种信号并统一排序：

- **向量** —— 本地哈希 `LocalEmbedder` 生成嵌入，按 L2 距离召回最近邻。
- **全文** —— SeekDB 通过 `ft_document` 索引和 `MATCH(document) AGAINST (? IN BOOLEAN MODE)` 检索书名与作者。
- **标量** —— 对 `year`、`genre`、`price`、`user_rating`、`reviews` 等字段做结构化过滤。

图书检索用 **RRF（Reciprocal Rank Fusion，倒数排名融合）** 融合向量 + 全文 + 标量；对话记忆则用向量最近邻召回。该流程对离线友好：嵌入在导入时（`BookDataImporter`）一次性算好，因此查询阶段无需任何外部向量服务。（设计细节见 [`doc/hybrid-search-architecture.html`](doc/hybrid-search-architecture.html)。）

聊天界面中渲染的混合检索卡片：

![混合检索界面](doc/hybrid-search-view.png)

SeekDB 中底层数据模型（图书元数据 + 预计算向量嵌入）：

![混合检索数据模型](doc/hybrid-search-db.png)

## 技术栈

- Java 21、Spring Boot 3.3.4（WebFlux，响应式）
- AgentScope Java 2.0.3（`io.agentscope`）
- OceanBase / SeekDB JDBC、MongoDB 响应式驱动、Neo4j Java 驱动
- Reactor（projectreactor）
- 前端：原生 HTML/CSS/JS（无框架）

## 环境要求

- Git（用于获取固定版本的 Limen 子模块）
- JDK 21
- Maven 3.9+
- Docker 和 Compose v2

## 构建与运行

### 1. 启动基础设施

```bash
docker compose up -d
```

默认启动 SeekDB（`:2881`）、MongoDB（`:27017`）和 Nacos（`:8848`）。SeekDB 在新数据卷上执行 `plugins/seekdb-init/*.sql`。**请勿在已有数据库上重复执行初始化脚本，它会删除对话表和消息表。**

首次安装时，对话表和电商业务表为空。应用会单独导入图书数据，正常启动时保留已有对话。

| 可选服务 | 与默认服务一起启动 | 应用配置 |
| --- | --- | --- |
| Redis（`:6379`） | `docker compose --profile redis up -d` | `AGENT_STATE_BACKEND=redis` |
| Neo4j（`:7687`） | `docker compose --profile neo4j up -d` | `SPRING_PROFILES_ACTIVE=oceanbase` |

用 `docker compose --profile redis --profile neo4j up -d` 启动原有的五个服务。关闭时保留相同的 profile 参数，改用 `down`。Compose profile 只控制容器，应用需单独配置。已使用 `plugins/neo4j/start.sh` 的用户请继续用该脚本启动 Neo4j，以复用原有数据卷并避免容器重名。

### 2. 配置模型密钥

LLM API Key **绝不**入库。以环境变量方式提供：

```bash
export AGENT_MODEL_API_KEY=sk-xxxxxxxxxxxxxxxx
```

（完整变量见 `.env.example`。）

### 3. 构建

首次克隆或 `libs/limen` 版本变更后，先安装固定版本的 Limen Java SDK。即使网关关闭，编译也需要该依赖。

```bash
git submodule update --init --recursive
mvn -f libs/limen/sdks/java/pom.xml -DskipTests install
mvn clean package -DskipTests
```

运行 `mvn verify` 执行单元测试和质量检查，或用 `mvn verify -Pintegration` 加入集成测试（需 Docker）。

### 4. 运行

```bash
java -jar target/agent-hub-1.0.0.jar
# 或开发期直接：
mvn spring-boot:run
```

### 5. 打开界面

访问 `http://localhost:8080/chat.html`（先用验证码或微信扫码登录）。

### Profile 切换

| Profile      | 说明                           |
| ------------ | ---------------------------- |
| `seekdb`（默认） | 基于 SeekDB + MongoDB 的电商问数。   |
| `mongo`      | 同样的业务，MongoDB 作为主存储。         |
| `oceanbase`  | 基于 Neo4j 的 OceanBase 知识图谱问答。 |

```bash
java -jar target/agent-hub-1.0.0.jar --spring.profiles.active=oceanbase
```

## 配置项

| 变量                     | 必填           | 默认值                                                  | 说明                        |
| ---------------------- | ------------ | ---------------------------------------------------- | ------------------------- |
| `AGENT_MODEL_API_KEY`  | ✅            | —                                                    | 混元 / LKEAP API Key。       |
| `AGENT_MODEL_BASE_URL` | ❌            | `https://api.lkeap.cloud.tencent.com/plan/anthropic` | Anthropic 兼容网关。           |
| `AGENT_MODEL_NAME`     | ❌            | `hy4-preview`                                        | 模型名。                      |
| `NEO4J_URI`            | ❌（oceanbase） | `bolt://localhost:7687`                              | Neo4j bolt 地址。            |
| `NEO4J_USER`           | ❌            | `neo4j`                                              | Neo4j 用户。                 |
| `NEO4J_PASSWORD`       | ❌            | `oceanbase123`                                       | Neo4j 密码（本地演示）。           |
| `SEEKDB_PASSWORD`      | ❌            | （空）                                                  | SeekDB/OceanBase JDBC 密码。 |
| `AGENT_QUOTA_ENABLED` | ❌ | `true` | 启用每用户并发与每日 token 配额。 |
| `AGENT_QUOTA_MAX_CONCURRENT` | ❌ | `2` | 每用户同时进行的轮次上限。 |
| `AGENT_QUOTA_DAILY_TOKENS` | ❌ | `500000` | 每用户每日 token 预算（自然日重置）。 |
| `AGENT_QUOTA_MAX_TOKENS_PER_TURN` | ❌ | `0` | 单轮 token 上限；`0` 表示不限制（默认，行为不变）。 |
| `AGENT_ATTACH_MAX_FILES` | ❌ | `5` | 每轮最多接收的附件数。 |
| `AGENT_ATTACH_MAX_SINGLE_BYTES` | ❌ | `2097152` | 单个附件解码后的最大字节数。 |
| `AGENT_ATTACH_MAX_TOTAL_BYTES` | ❌ | `6291456` | 一轮全部附件的最大字节数。 |
| `AGENT_ATTACH_MAX_TEXT_CHARS` | ❌ | `6000` | 单个附件抽取文本的最大字符数。 |
| `AGENT_ATTACH_PDF_ENABLED` | ❌ | `true` | 是否允许 PDF 附件（PDFBox 有界文本抽取）。 |
| `AGENT_ATTACH_MAX_PDF_PAGES` | ❌ | `10` | 单个 PDF 最多扫描页数。 |
| `AGENT_CONSTRAIN_ENABLED` | ❌ | `true` | 启用工具执行前策略门禁。 |
| `AGENT_VERIFY_ENABLED` | ❌ | `true` | 启用工具结果验证与答案数字溯源。 |
| `AGENT_VERIFY_ANNOTATE` | ❌ | `true` | 把验证失败原因标注进工具结果。 |
| `AGENT_CORRECT_ENABLED` | ❌ | `true` | 启用错误分类与有界恢复。 |
| `AGENT_CORRECT_MAX_RECOVERIES` | ❌ | `6` | 单轮恢复次数硬上限，超出转人工。 |

### Constrain：最小权限工具策略

每次工具调用在真实工具方法执行前都要经过 `ConstrainedAgentTool`。策略在 `ToolPolicyRegistry`
中声明（allow/deny/ask、风险等级、必填参数、取值白名单、长度与委托深度上限）。未声明策略的工具
以及拿不到调用者上下文的请求一律**默认拒绝**；被拒调用根本不会执行，而是返回带可读原因的
`DENIED` 结果供模型自行改路。内置策略覆盖所有项目自带工具，因此默认配置保持原有行为。
`agent.constrain.policies.<tool>.decision` 可在不改代码的情况下覆盖决策（例如临时下线某工具）。
高风险写工具标记为 `ASK`，仍由工具内部的 `ApprovalService` 完成人工审批。

### Verify：结果契约与答案溯源

- `VerificationGate` 在工具结果回填模型前检查空结果、不合理数值与可疑内容（提示注入 / 凭据泄露），
  并把可读原因标注进结果，让模型能换工具或说明限制。
- 每轮下发 `verification` SSE 事件，报告答案中的数字是否可追溯到工具结果；前端只在溯源失败时提示。
- 校验是旁路能力：不改写助手正文、不让轮次失败。

### Correct：分类恢复与次数上限

- 工具/轮次错误被分类为 `TRANSIENT` / `PERMANENT` / `POLICY_DENIED` / `VERIFICATION_FAILED` /
  `BUDGET_EXCEEDED` / `CANCELLED`，每类映射到有界 `RETRY`、带纠正提示的 `CONTINUE`、`COMPENSATE`、
  `ESCALATE` 或 `STOP`。
- `RecoveryBudget` 按轮次 / 错误类别 / 工具三个维度限制尝试次数，超限强制 `ESCALATE`，
  避免同一错误反复重试烧掉整个 token 预算。
- 幂等键由「会话 + 轮次 + 工具 + 排序后的参数」确定性生成，使写工具的重试安全。
- 每次决策下发 `recovery` SSE 事件，前端只在需要关注时提示。

### 人在回路、多模态与单轮预算

- 工具触发的审批可由创建者通过 `GET /api/agent/approvals/{id}` 查询状态；聊天卡片轮询该接口，
  刷新页面或第二个标签页都会收敛到同一终态，过期审批会经命令总线发布为拒绝结果。
- 输入框支持图片、文本/JSON 与 PDF；上述限制均可通过环境变量配置，PDF 文本抽取同时受页数与
  字符数约束，解析失败只跳过该附件而不会让整轮对话失败。
- `AGENT_QUOTA_MAX_TOKENS_PER_TURN` 独立于每日配额，限制单轮 ReAct 的 token 总量。触顶后立即
  中断后续模型调用，并在 SSE 中下发 `notice` 与 `usage`（已用 token + 预算），前端在顶栏展示。
  默认 `0` 与改造前行为完全一致。

助手气泡的 Markdown 渲染器位于 `static/js/markdown.js`（先转义再解析、链接仅允许
`http`/`https`/`mailto`、支持任务列表与代码语言标签），并由 `src/test/js/markdown.test.js`
的 Node 单测覆盖。

## Limen 网关接入

所有工具调用本来就会经过 `ConstrainedAgentTool`。配置 `limen.enabled=true` 后，真实工具执行前还会通过固定版本的 `limen-sdk-java` 子模块把同一次调用提交给 Limen 网关：

- 本地 `ConstrainGate` 拒绝：立即拦截，不发起网络请求。
- Limen 拒绝：拦截，工具结果里带回原因与 `limen_trace_id`。
- Limen 升级审批或本地 ASK：仍走工具自带的 `ApprovalService` 审批流程。
- Limen 放行：工具照常执行。

网关收到的 `session_id = AgentCallContext.conversationId()`，因此跨工具调用的状态保持连续。凭据以 bearer token 发送，SDK 不会记录凭据，也不会自动重试 `POST /v1/invoke`。

| 变量 | 默认值 | 作用 |
| --- | --- | --- |
| `LIMEN_ENABLED` | `false` | 开启外部决策步骤 |
| `LIMEN_BASE_URL` | `http://127.0.0.1:8080` | 网关地址 |
| `LIMEN_TOKEN` | 空 | Bearer token；留空表示网关未开启鉴权 |
| `LIMEN_AGENT_ID` | `seek-react-agent` | 网关舰队视图里的 `agent_id` |
| `LIMEN_FAIL_OPEN` | `false` | 网关不可达时默认拒绝，不要改成 true |
| `LIMEN_TIMEOUT_MS` | `250` | 决策超时；超时按降级拒绝处理 |

## 项目结构

```
agent-hub/
├── src/main/java/com/riemann/agent/
│   ├── presentation/   # HTTP/SSE 控制器、认证、静态 UI
│   ├── application/    # 用例：ConversationAppService、MemoryExtractor、AgentEventMapper
│   ├── domain/         # 模型与端口：Conversation、Message、AgentEvent、AgentPersona、*Repository
│   └── infrastructure/ # 适配器：AgentToolkit（@Tool）、SeekDb 仓储、HybridSearch、LocalEmbedder、config
├── src/main/resources/ # application.yml、static/chat.html（A2UI 渲染器）
├── example/            # 独立示例目录，不参与主应用构建
├── plugins/            # 可插拔组件
│   ├── seekdb-init/    # SeekDB 初始化 SQL（docker 挂载到 /init）
│   ├── neo4j/          # Neo4j（OceanBase 知识图谱）本地启动脚本
│   └── oceanbase-kg/   # （子工程）Python 爬虫 + 知识图谱构建
├── doc/                # 架构图（architecture.png）与专项设计文档
├── sql/                # 图书 CSV 数据和可选的 SeekDB 向量索引脚本
├── docker-compose.yml  # SeekDB + MongoDB + Nacos（可选 Redis / Neo4j）
└── pom.xml
```

## 子工程

- **`plugins/oceanbase-kg/`** — 爬取 OceanBase 文档/代码/社区并构建 Neo4j 知识图谱的 Python 工具集，详见其 `requirements.txt` / `.env.example`。

## 许可证

[Apache License 2.0](LICENSE)。
