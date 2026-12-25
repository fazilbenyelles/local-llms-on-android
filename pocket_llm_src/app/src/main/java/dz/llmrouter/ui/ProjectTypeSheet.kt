package dz.llmrouter.ui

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
import dz.llmrouter.agent.ProjectType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectTypeSheet(
    current: ProjectType,
    projectName: String,
    onSelect: (ProjectType) -> Unit,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(projectName) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFFFAF6F0)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = Color(0xFFEFE7DA), modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Category, null, tint = Color(0xFFB26A00), modifier = Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text("Type de projet", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color(0xFF2A2826))
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; onRename(it) },
                label = { Text("Nom du projet", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(Modifier.height(10.dp))

            ProjectType.values().forEach { t ->
                val selected = t == current
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { onSelect(t); onDismiss() }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        when (t) {
                            ProjectType.WEB -> Icons.Default.Public
                            ProjectType.APP -> Icons.Default.Android
                            ProjectType.GAME -> Icons.Default.SportsEsports
                            ProjectType.UNKNOWN -> Icons.Default.AutoAwesome
                        },
                        null,
                        tint = if (selected) Color(0xFFB26A00) else Color(0xFF8A837A),
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            t.title,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            color = if (selected) Color(0xFFB26A00) else Color(0xFF2A2826)
                        )
                        Text(t.description, fontSize = 12.sp, color = Color(0xFF6F6B63))
                    }
                    if (selected) Icon(Icons.Default.CheckCircle, null, tint = Color(0xFFB26A00), modifier = Modifier.size(20.dp))
                }
                HorizontalDivider(color = Color(0xFFE6E2D8))
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
