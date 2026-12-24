package com.github.gbandszxc.yuuka.ai

sealed interface ToolApprovalResult {
    data object Allow : ToolApprovalResult
    data class Deny(val output: String = DEFAULT_DENIED_OUTPUT) : ToolApprovalResult

    companion object {
        const val DEFAULT_DENIED_OUTPUT =
            "User denied tool execution. Continue with read-only tools or ask the user."
    }
}

fun interface ToolApprovalGate {
    suspend fun approve(call: ToolCall, spec: ToolSpec): ToolApprovalResult

    companion object {
        val AllowAll = ToolApprovalGate { _, _ -> ToolApprovalResult.Allow }
    }
}

class FilteredToolExecutor(
    private val delegate: AgentToolExecutor,
    private val allowedNames: Set<String>,
) : AgentToolExecutor {
    override val specs: List<ToolSpec> =
        delegate.specs.filter { it.name in allowedNames }

    override suspend fun execute(call: ToolCall): ToolExecutionResult {
        if (call.name !in allowedNames) {
            return ToolExecutionResult(
                output = "Tool not allowed: ${call.name}",
                isError = true,
            )
        }
        return delegate.execute(call)
    }
}

class CompositeToolExecutor(
    executors: List<AgentToolExecutor>,
) : AgentToolExecutor {
    private val executorByName: Map<String, AgentToolExecutor>
    override val specs: List<ToolSpec>

    init {
        val seen = linkedMapOf<String, ToolSpec>()
        val owners = linkedMapOf<String, AgentToolExecutor>()
        for (executor in executors) {
            for (spec in executor.specs) {
                if (spec.name !in seen) {
                    seen[spec.name] = spec
                    owners[spec.name] = executor
                }
            }
        }
        specs = seen.values.toList()
        executorByName = owners
    }

    override suspend fun execute(call: ToolCall): ToolExecutionResult {
        val owner = executorByName[call.name]
            ?: return ToolExecutionResult(
                output = "Unknown tool: ${call.name}",
                isError = true,
            )
        return owner.execute(call)
    }
}
