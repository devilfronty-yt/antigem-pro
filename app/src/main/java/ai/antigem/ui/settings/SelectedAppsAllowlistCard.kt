package ai.antigem.ui.settings

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.automation.AutomationAppPolicy
import ai.antigem.theme.QuotaGreen

private data class InstalledAppEntry(val label: String, val packageName: String)

/**
 * Settings card for restricting Android Automation to user-selected apps only.
 */
@Composable
fun SelectedAppsAllowlistCard(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { AutomationAppPolicy.init(context) }
    val policy by AutomationAppPolicy.state.collectAsState()

    var search by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    val installedApps by remember {
        mutableStateOf(
            runCatching {
                val pm = context.packageManager
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                    0
                ).map {
                    InstalledAppEntry(
                        label = it.loadLabel(pm).toString(),
                        packageName = it.activityInfo.packageName
                    )
                }.distinctBy { it.packageName }
                    .filter { it.packageName != context.packageName }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        )
    }

    val filteredApps = remember(installedApps, search) {
        if (search.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(search, ignoreCase = true) ||
                it.packageName.contains(search, ignoreCase = true)
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = cardBorder
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = if (policy.enabled) QuotaGreen else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Selected-App Strict Allowlist",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (policy.enabled) {
                            "${policy.allowedPackages.size} app(s) allowed — all other apps blocked"
                        } else {
                            "Off — agents can access any installed app"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }
                Switch(
                    checked = policy.enabled,
                    onCheckedChange = { AutomationAppPolicy.setAllowlistEnabled(context, it) }
                )
            }

            if (policy.enabled) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (expanded) "Hide App Picker" else "Choose Allowed Apps (${policy.allowedPackages.size})")
                    }
                    if (policy.allowedPackages.isNotEmpty()) {
                        TextButton(
                            onClick = { AutomationAppPolicy.setAllowedPackages(context, emptySet()) }
                        ) {
                            Text("Clear")
                        }
                    }
                }

                if (expanded) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        placeholder = { Text("Search installed apps...") }
                    )

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        filteredApps.take(120).forEach { app ->
                            val selected = app.packageName in policy.allowedPackages
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        AutomationAppPolicy.setPackageAllowed(context, app.packageName, !selected)
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = {
                                        AutomationAppPolicy.setPackageAllowed(context, app.packageName, it)
                                    }
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        app.label,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        app.packageName,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = QuotaGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
