package com.riemann.agent.infrastructure.config;

import com.riemann.agent.application.AgentPersonaProvider;
import com.riemann.agent.domain.AgentPersona;
import com.riemann.agent.infrastructure.loop.AgentLoopProperties;
import com.riemann.agent.infrastructure.loop.AgentScopeLoopEngine;
import com.riemann.agent.infrastructure.loop.LoopEngine;
import com.riemann.agent.infrastructure.observability.AgentScopeMiddlewareChain;
import com.riemann.agent.infrastructure.toolkit.ToolResultGovernor;
import com.riemann.agent.infrastructure.toolkit.policy.ConstrainAudit;
import com.riemann.agent.infrastructure.toolkit.policy.ConstrainGate;
import com.riemann.agent.infrastructure.toolkit.policy.ConstrainedAgentTool;
import com.riemann.agent.infrastructure.toolkit.policy.LimenDecisionSource;
import com.riemann.agent.infrastructure.toolkit.tools.SaveMemoryTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekBookCountByYearTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekBookSearchTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekForkSandboxTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekHybridSearchTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekSandboxWriteTool;
import com.riemann.agent.infrastructure.toolkit.tools.SeekSqlQueryTool;
import com.riemann.agent.infrastructure.toolkit.verify.VerificationHook;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.ToolkitConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Shared ReAct runtime with profile-specific toolkits. */
@Configuration
@Profile({"seekdb", "mongo"})
public class AgentConfig {

    /**
     * 工具容器 —— 单独暴露成 Bean，而不是在 {@code reactAgent()} 里 new 一个局部变量。
     *
     * <p><b>为什么必须是 Bean：</b>A2A 协作需要把「运行时从 Nacos 发现到的对端智能体」动态注册成工具 （见 {@code
     * RemoteAgentToolRegistrar}）。如果 Toolkit 是方法内局部变量，外部拿不到引用， 动态增删就无从下手——这也是改造前「发现得到但协作不了」的结构性原因之一。
     *
     * <p>{@code allowToolDeletion(true)} 是动态注册的前提：对端下线时要能把工具摘掉， 否则模型会一直看到一个调用必然失败的工具。
     */
    @Bean
    @Profile("seekdb")
    public Toolkit agentToolkit(
            com.riemann.agent.auth.PilotAccess pilot,
            SeekHybridSearchTool seekHybridSearchTool,
            SeekForkSandboxTool seekForkSandboxTool,
            SeekSandboxWriteTool seekSandboxWriteTool,
            SeekSqlQueryTool seekSqlQueryTool,
            SeekBookSearchTool seekBookSearchTool,
            SeekBookCountByYearTool seekBookCountByYearTool,
            SaveMemoryTool saveMemoryTool,
            @Qualifier("toolExecutionConfig") ExecutionConfig toolExecutionConfig,
            @Value("${agent.toolkit.parallel:true}") boolean parallel,
            ConstrainGate constrainGate,
            ConstrainAudit constrainAudit,
            LimenDecisionSource limenDecisionSource) {
        Toolkit toolkit =
                new Toolkit(
                        ToolkitConfig.builder()
                                .allowToolDeletion(true)
                                // 并行执行：模型一次返回多个 tool_use 时并发跑。
                                // 前提是工具如实声明 readOnly / concurrencySafe —— 写库工具（save_memory、
                                // seek_fork_sandbox / seek_write_sandbox / seek_commit_sandbox /
                                // seek_discard_sandbox）已显式标 concurrencySafe=false，框架不会并发调度它们。
                                .parallel(parallel)
                                // 工具层超时/重试沿用 agent.execution.tool.*（单次超时、默认不重试）
                                .executionConfig(toolExecutionConfig)
                                .build());
        // 把带有 @Tool 方法的 POJO 逐个注册进 AgentScope 的 Toolkit
        if (!pilot.enabled()) {
            toolkit.registerTool(seekHybridSearchTool);
            toolkit.registerTool(seekForkSandboxTool);
            toolkit.registerTool(seekSandboxWriteTool);
            toolkit.registerTool(seekSqlQueryTool);
            toolkit.registerTool(saveMemoryTool);
        }
        toolkit.registerTool(seekBookSearchTool);
        toolkit.registerTool(seekBookCountByYearTool);
        // 统一包一层执行前门禁：取回框架为每个 @Tool 方法生成的 AgentTool，
        // 换成 ConstrainedAgentTool。这样连「一个类多个工具方法」也自动覆盖。
        constrainAll(toolkit, constrainGate, constrainAudit, limenDecisionSource);
        return toolkit;
    }

    /**
     * 把 Toolkit 中当前所有工具替换为门禁版本。
     *
     * <p>{@code @Tool} 是方法级注解，硬编码工具名单会漂移；遍历 {@code getToolNames()} 以框架实际注册结果为准，多工具方法类（如
     * seek_write/commit/discard_sandbox）同样覆盖。
     */
    public static void constrainAll(Toolkit toolkit, ConstrainGate gate, ConstrainAudit audit) {
        constrainAll(toolkit, gate, audit, null);
    }

    public static void constrainAll(
            Toolkit toolkit, ConstrainGate gate, ConstrainAudit audit, LimenDecisionSource limen) {
        for (String name : new java.util.ArrayList<>(toolkit.getToolNames())) {
            io.agentscope.core.tool.AgentTool registered = toolkit.getTool(name);
            if (registered instanceof ConstrainedAgentTool) {
                continue;
            }
            toolkit.removeTool(name);
            toolkit.registerAgentTool(new ConstrainedAgentTool(registered, gate, audit, limen));
        }
    }

    /** 供 A2A 注册器复用：把动态工具也纳入同一道门禁。 */
    public static io.agentscope.core.tool.AgentTool constrain(
            io.agentscope.core.tool.AgentTool delegate, ConstrainGate gate, ConstrainAudit audit) {
        return constrain(delegate, gate, audit, null);
    }

    public static io.agentscope.core.tool.AgentTool constrain(
            io.agentscope.core.tool.AgentTool delegate,
            ConstrainGate gate,
            ConstrainAudit audit,
            LimenDecisionSource limen) {
        return new ConstrainedAgentTool(delegate, gate, audit, limen);
    }

    /**
     * 构建 ReActAgent：sysPrompt 由 AgentPersona 渲染得到， 因此“切换行业”只需更换 AgentPersona（来自 yml 或数据库）。 底层 LLM
     * 客户端复用无 profile 限制的 {@link ModelConfig#agentModel}。
     *
     * <p><b>三个框架原生能力做成开关（默认关）：</b>它们都会改变模型可见的工具集/提示词， 属于「会显著影响行为」的改动，因此不在代码里替使用者拍板，而是交给配置 + 评测决定：
     *
     * <ul>
     *   <li>{@code agent.native.task-list}：注入待办清单工具与任务提醒中间件，
     *       让模型在多步任务里显式维护「已做/待做」。适合复杂多步问数，简单问答会被噪声干扰。
     *   <li>{@code agent.native.meta-tool}：暴露元工具，让模型能自查可用工具。
     *   <li>{@code agent.native.pending-tool-recovery}：工具执行中被中断后的恢复能力，
     *       与「停止生成」配合使用。语义依赖框架内部状态机，建议在真实模型环境验证后再开。
     * </ul>
     */
    @Bean
    @Profile("mongo")
    public Toolkit mongoToolkit(
            SaveMemoryTool memory,
            @Qualifier("toolExecutionConfig") ExecutionConfig execution,
            ConstrainGate gate,
            ConstrainAudit audit,
            LimenDecisionSource decisions) {
        Toolkit toolkit =
                new Toolkit(
                        ToolkitConfig.builder()
                                .allowToolDeletion(true)
                                .executionConfig(execution)
                                .build());
        toolkit.registerTool(memory);
        constrainAll(toolkit, gate, audit, decisions);
        return toolkit;
    }

    @Bean
    public ReActAgent reactAgent(
            org.springframework.core.env.Environment environment,
            AgentPersonaProvider personaProvider,
            Model agentModel,
            Toolkit agentToolkit,
            ObjectProvider<AgentScopeMiddlewareChain> middlewareChain,
            ObjectProvider<ToolResultGovernor> toolGovernor,
            ObjectProvider<VerificationHook> verificationHook,
            @Qualifier("modelExecutionConfig") ExecutionConfig modelExecutionConfig,
            @Qualifier("toolExecutionConfig") ExecutionConfig toolExecutionConfig,
            FallbackModelHolder fallbackModelHolder,
            AgentLoopProperties loopProperties,
            @Value("${agent.native.task-list:false}") boolean enableTaskList,
            @Value("${agent.native.meta-tool:false}") boolean enableMetaTool,
            @Value("${agent.native.pending-tool-recovery:false}")
                    boolean enablePendingToolRecovery) {
        AgentPersona persona = personaProvider.getPersona();

        boolean mongo = environment.matchesProfiles("mongo");
        String prompt =
                mongo
                        ? String.join(
                                "\n",
                                persona.roleName(),
                                persona.domainDescription(),
                                persona.outputFormat(),
                                "Use only the conversation, recalled memories and available tools. Never claim to have queried external tables.")
                        : persona.renderSystemPrompt();
        ReActAgent.Builder builder =
                ReActAgent.builder()
                        .name(mongo ? "mongo-react-agent" : "seek-react-agent")
                        .sysPrompt(prompt)
                        .model(agentModel)
                        .toolkit(agentToolkit)
                        .maxIters(loopProperties.getMaxIters())
                        // 超时/重试：显式下发，避免沿用框架「模型 5 分钟、工具 5 分钟」的宽兜底默认值
                        .modelExecutionConfig(modelExecutionConfig)
                        .toolExecutionConfig(toolExecutionConfig)
                        // 原生能力开关（默认关，见方法注释）
                        .enableTaskList(enableTaskList)
                        .enableMetaTool(enableMetaTool)
                        .enablePendingToolRecovery(enablePendingToolRecovery);
        // 工具结果治理：单次截断 + 单轮预算 + 连续失败熔断。
        // 同一个实例既做 Hook（改写 PostActingEvent 里的结果）又做 Middleware
        // （onActing 里拿到本轮 RuntimeContext，把 toolCallId 与轮次绑定）。
        toolGovernor.ifAvailable(governor -> builder.hook(governor).middleware(governor));
        // 结果验证：在工具结果回填模型前检查契约与可疑内容（旁路，失败不影响主链路）。
        verificationHook.ifAvailable(builder::hook);
        // 降级：仅在配置了 agent.model.fallback.name 时启用
        if (fallbackModelHolder != null && fallbackModelHolder.isPresent()) {
            builder.fallbackModel(fallbackModelHolder.model());
        }
        // 可观测性（Langfuse）：仅 langfuse.enabled=true 时容器里才有该链，否则保持零开销
        middlewareChain.ifAvailable(chain -> chain.middlewares().forEach(builder::middleware));
        return builder.build();
    }

    /** Exposes the current ReActAgent through the new LoopEngine SPI. */
    @Bean
    public LoopEngine seekdbLoopEngine(ReActAgent reactAgent) {
        return new AgentScopeLoopEngine(reactAgent);
    }
}
