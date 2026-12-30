package ai.antigem.ui.pro

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.automation.AutomationAppPolicy
import ai.antigem.data.localllm.ProviderRouter
import ai.antigem.data.teams.ParallelWorkflowRunner
import kotlinx.coroutines.launch

private val ProCyan = Color(0xFF00E5FF)
private val ProViolet = Color(0xFF7C4DFF)
private val ProEmerald = Color(0xFF00E676)
private val ProAmber = Color(0xFFFFC400)
private val ProRose = Color(0xFFFF5252)

/**
 * Eye-catching AntiGem Pro Command Center combining:
 * 1. Unlimited Provider Router (Local Ollama / HF Space / BYOK Failover + Context Compaction)
 * 2. Selected-App Strict Allowlist status
 * 3. Parallel Multi-Agent DAG Workflow Runner
 */
@Composable
fun ProControlCenter(
    modifier: Modifier = Modifier,
    onOpenAutomationSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        ProviderRouter.init(context)
        AutomationAppPolicy.init(context)
    }

    val endpoints by ProviderRouter.endpoints.collectAsState()
    val compactionOn by ProviderRouter.compactionEnabled.collectAsState()
    val policy by AutomationAppPolicy.state.collectAsState()
    val workflow by ParallelWorkflowRunner.state.collectAsState()

    var goalInput by remember { mutableStateOf("") }
    var customBaseUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("qwen2.5-coder-1.5b-instruct") }
    var customApiKey by remember { mutableStateOf("") }
    var showAddEndpoint by remember { mutableStateOf(false) }

    val proGradient = Brush.linearGradient(listOf(ProViolet.copy(alpha = 0.22f), ProCyan.copy(alpha = 0.16f)))
    val borderGradient = Brush.linearGradient(listOf(ProViolet.copy(alpha = 0.65f), ProCyan.copy(alpha = 0.65f)))

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(proGradient)
                .border(BorderStroke(1.2.dp, borderGradient), RoundedCornerShape(20.dp))
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(ProEmerald)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "DEVILFORGE AI ENGINE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                        color = ProCyan
                    )
                }
                Text(
                    "Unlimited Local & Multi-Agent Workspace",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Local Ollama / HF Spaces + BYOK Failover • Selected-App Guard • Parallel DAG Agents",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                )
            }
        }

        // Selected-App Guard Pill Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            border = BorderStroke(1.dp, if (policy.enabled) ProEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Security,
                    contentDescription = null,
                    tint = if (policy.enabled) ProEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Selected-App Strict Allowlist", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        if (policy.enabled) "${policy.allowedPackages.size} app(s) permitted; others blocked"
                        else "Disabled — tap to restrict agents to specific apps",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }
                if (onOpenAutomationSettings != null) {
                    FilledTonalButton(onClick = onOpenAutomationSettings) {
                        Text("Configure")
                    }
                }
            }
        }

        // Unlimited Provider Pool & Token Saver Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AllInclusive, contentDescription = null, tint = ProCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("Provider Failover & Token Saver", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAddEndpoint = !showAddEndpoint }) {
                        Text(if (showAddEndpoint) "Close" else "+ Add Endpoint")
                    }
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Smart Context Compaction", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Text("Shortens older messages in long conversations", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    Switch(
                        checked = compactionOn,
                        onCheckedChange = { ProviderRouter.setCompactionEnabled(context, it) }
                    )
                }

                if (showAddEndpoint) {
                    OutlinedTextField(
                        value = customBaseUrl,
                        onValueChange = { customBaseUrl = it },
                        label = { Text("Base URL (HF Space / Ollama / Cloud API)") },
                        placeholder = { Text("https://user-space.hf.space/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customModel,
                        onValueChange = { customModel = it },
                        label = { Text("Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customApiKey,
                        onValueChange = { customApiKey = it },
                        label = { Text("API Key (optional for local/HF)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (customBaseUrl.isNotBlank() && customModel.isNotBlank()) {
                                val newEp = ProviderRouter.Endpoint(
                                    id = "custom-${System.currentTimeMillis()}",
                                    name = "Custom (${customModel.take(18)})",
                                    kind = if (customBaseUrl.contains("hf.space")) ProviderRouter.Kind.HF_SPACE_LLAMACPP
                                    else ProviderRouter.Kind.CLOUD_GPU_REMOTE,
                                    baseUrl = customBaseUrl.trim(),
                                    model = customModel.trim(),
                                    apiKey = customApiKey.trim(),
                                    enabled = true
                                )
                                ProviderRouter.saveEndpoints(context, listOf(newEp) + endpoints)
                                customBaseUrl = ""
                                customApiKey = ""
                                showAddEndpoint = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save & Prioritize Endpoint")
                    }
                }

                endpoints.forEach { ep ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(ep.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${ep.model} • ${if (ep.kind.isUnlimited) "Unlimited" else "BYOK"}",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (ep.kind.isUnlimited) ProEmerald else ProAmber
                            )
                        }
                        Switch(
                            checked = ep.enabled,
                            onCheckedChange = { checked ->
                                ProviderRouter.saveEndpoints(
                                    context,
                                    endpoints.map { if (it.id == ep.id) it.copy(enabled = checked) else it }
                                )
                            }
                        )
                    }
                }
            }
        }

        // Parallel Multi-Agent Workflow Runner Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Hub, contentDescription = null, tint = ProViolet)
                    Spacer(Modifier.width(8.dp))
                    Text("Parallel Multi-Agent Workflow", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }

                OutlinedTextField(
                    value = goalInput,
                    onValueChange = { goalInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Enter engineering goal or task") },
                    placeholder = { Text("e.g. Build a REST API client with retry & tests") },
                    minLines = 2
                )

                Button(
                    onClick = {
                        if (goalInput.isNotBlank() && !workflow.running) {
                            scope.launch {
                                ParallelWorkflowRunner.runPipeline(context, goalInput.trim())
                            }
                        }
                    },
                    enabled = goalInput.isNotBlank() && !workflow.running,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (workflow.running) "Running Parallel Agents..." else "Run 4-Agent Parallel Pipeline")
                }

                if (workflow.nodes.isNotEmpty()) {
                    workflow.nodes.values.forEach { np ->
                        val statusColor by animateColorAsState(
                            when (np.status) {
                                ParallelWorkflowRunner.NodeStatus.PENDING -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                ParallelWorkflowRunner.NodeStatus.RUNNING -> ProCyan
                                ParallelWorkflowRunner.NodeStatus.DONE -> ProEmerald
                                ParallelWorkflowRunner.NodeStatus.FAILED -> ProRose
                            },
                            label = "nodeStatusColor"
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(np.node.role, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text(
                                    np.status.name + if (np.elapsedMs > 0) " (${np.elapsedMs}ms)" else "",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = statusColor
                                )
                            }
                            np.providerName?.let {
                                Text("via $it", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                            }
                            if (np.error != null) {
                                Text(np.error, fontSize = 11.5.sp, color = ProRose)
                            } else if (np.output.isNotBlank()) {
                                Text(np.output.take(260) + if (np.output.length > 260) "…" else "", fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
