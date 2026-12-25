package dz.llmrouter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.llmrouter.agent.WorkMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkModeSheet(
    current: WorkMode,
    onSelect: (WorkMode) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFFFAF6F0)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = Color(0xFFEFE7DA), modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Tune, null, tint = Color(0xFFB26A00), modifier = Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text("Mode de travail", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color(0xFF2A2826))
            }
            Spacer(Modifier.height(14.dp))

            WorkMode.values().forEach { mode ->
                val selected = mode == current
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) Color(0xFFFCE8D9) else Color(0xFFF4F1EA),
                    border = BorderStroke(1.dp, if (selected) Color(0xFFD97757) else Color(0xFFE6E2D8)),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .clickable { onSelect(mode); onDismiss() }
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (mode) {
                                WorkMode.REVIEW -> Icons.Default.TouchApp
                                WorkMode.PLAN -> Icons.Default.FormatListBulleted
                                WorkMode.AUTO -> Icons.Default.Bolt
                            },
                            null,
                            tint = if (selected) Color(0xFFB26A00) else Color(0xFF8A837A),
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                mode.title,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = if (selected) Color(0xFFB26A00) else Color(0xFF2A2826)
                            )
                            Text(
                                mode.description,
                                fontSize = 12.sp,
                                color = Color(0xFF6F6B63),
                                lineHeight = 16.sp
                            )
                        }
                        if (selected) {
                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFFB26A00), modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
