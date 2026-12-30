package ai.antigem.data.teams

import android.content.Context
import ai.antigem.data.localllm.ProviderRouter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Parallel Multi-Agent DAG Workflow Runner.
 *
 * Fans out independent agent roles (e.g. Architect -> [Coder, Reviewer, Tester] -> Synthesizer)
 * concurrently via [ProviderRouter], tracking live per-node status, elapsed time, and provider used.
 */
object ParallelWorkflowRunner {

    enum class NodeStatus { PENDING, RUNNING, DONE, FAILED }

    data class AgentNode(
        val id: String,
        val role: String,
        val systemPrompt: String,
        val dependsOn: List<String> = emptyList()
    )

    data class NodeProgress(
        val node: AgentNode,
        val status: NodeStatus = NodeStatus.PENDING,
        val output: String = "",
        val error: String? = null,
        val providerName: String? = null,
        val elapsedMs: Long = 0L
    )

    data class WorkflowState(
        val running: Boolean = false,
        val goal: String = "",
        val nodes: Map<String, NodeProgress> = emptyMap(),
        val finalSummary: String? = null
    )

    private val _state = MutableStateFlow(WorkflowState())
    val state: StateFlow<WorkflowState> = _state.asStateFlow()

    /** Default 3-stage parallel engineering pipeline. */
    fun defaultEngineeringPipeline(): List<AgentNode> = listOf(
        AgentNode(
            id = "architect",
            role = "System Architect",
            systemPrompt = "Break the user's goal into a concise, actionable technical plan with clear modules and edge cases."
        ),
        AgentNode(
            id = "coder",
            role = "Implementation Engineer",
            systemPrompt = "Given the architecture plan, write clean, production-ready implementation steps and code.",
            dependsOn = listOf("architect")
        ),
        AgentNode(
            id = "reviewer",
            role = "Security & Code Reviewer",
            systemPrompt = "Audit the architecture plan for bugs, security risks, race conditions, and performance issues.",
            dependsOn = listOf("architect")
        ),
        AgentNode(
            id = "synthesizer",
            role = "Lead Synthesizer",
            systemPrompt = "Merge the implementation and review feedback into one crisp, final verified solution.",
            dependsOn = listOf("coder", "reviewer")
        )
    )

    suspend fun runPipeline(
        context: Context,
        goal: String,
        nodes: List<AgentNode> = defaultEngineeringPipeline(),
        maxConcurrency: Int = 3
    ): WorkflowState = coroutineScope {
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 6))
        val progressMap = nodes.associate { it.id to NodeProgress(it) }.toMutableMap()
        _state.value = WorkflowState(running = true, goal = goal, nodes = progressMap.toMap())

        try {
            val completed = mutableSetOf<String>()
            val remaining = nodes.toMutableList()

            while (remaining.isNotEmpty()) {
                val ready = remaining.filter { node -> node.dependsOn.all { it in completed } }
                if (ready.isEmpty()) {
                    // Unresolvable dependency cycle or upstream failure: mark remaining as failed
                    remaining.forEach { n ->
                        progressMap[n.id] = progressMap.getValue(n.id).copy(
                            status = NodeStatus.FAILED,
                            error = "Skipped due to unmet or failed dependency."
                        )
                    }
                    _state.value = _state.value.copy(nodes = progressMap.toMap())
                    break
                }

                ready.map { node ->
                    async {
                        semaphore.withPermit {
                            val start = System.currentTimeMillis()
                            progressMap[node.id] = progressMap.getValue(node.id).copy(status = NodeStatus.RUNNING)
                            _state.value = _state.value.copy(nodes = progressMap.toMap())

                            val depContext = node.dependsOn.mapNotNull { depId ->
                                progressMap[depId]?.takeIf { it.output.isNotBlank() }?.let {
                                    "### Output from ${it.node.role}:\n${it.output}"
                                }
                            }.joinToString("\n\n")

                            val userPrompt = buildString {
                                append("Goal: ").append(goal)
                                if (depContext.isNotBlank()) {
                                    append("\n\nUpstream context:\n").append(depContext)
                                }
                            }

                            val res = ProviderRouter.chatWithFailover(
                                context = context,
                                messages = listOf(
                                    ProviderRouter.ChatMessage("system", node.systemPrompt),
                                    ProviderRouter.ChatMessage("user", userPrompt)
                                )
                            )
                            val elapsed = System.currentTimeMillis() - start
                            res.onSuccess { out ->
                                progressMap[node.id] = progressMap.getValue(node.id).copy(
                                    status = NodeStatus.DONE,
                                    output = out.content,
                                    providerName = out.usedEndpoint.name,
                                    elapsedMs = elapsed
                                )
                                synchronized(completed) { completed.add(node.id) }
                            }.onFailure { err ->
                                progressMap[node.id] = progressMap.getValue(node.id).copy(
                                    status = NodeStatus.FAILED,
                                    error = err.message ?: "Unknown error",
                                    elapsedMs = elapsed
                                )
                            }
                            _state.value = _state.value.copy(nodes = progressMap.toMap())
                        }
                    }
                }.awaitAll()

                remaining.removeAll(ready.toSet())
                if (ready.any { progressMap[it.id]?.status == NodeStatus.FAILED }) {
                    // Continue so independent branches can finish, dependent ones will be skipped next pass
                }
            }

            val summary = progressMap["synthesizer"]?.output?.takeIf { it.isNotBlank() }
                ?: progressMap.values.lastOrNull { it.status == NodeStatus.DONE }?.output
            val finalState = WorkflowState(
                running = false,
                goal = goal,
                nodes = progressMap.toMap(),
                finalSummary = summary
            )
            _state.value = finalState
            finalState
        } finally {
            // Cancelled (e.g. the dialog was closed) or crashed: unlock the Run button.
            if (_state.value.running) {
                _state.value = _state.value.copy(
                    running = false,
                    nodes = _state.value.nodes.mapValues { (_, p) ->
                        if (p.status == NodeStatus.RUNNING || p.status == NodeStatus.PENDING) {
                            p.copy(status = NodeStatus.FAILED, error = "Stopped before it finished.")
                        } else p
                    }
                )
            }
        }
    }
}
