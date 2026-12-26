package de.felixneumann.hydr8m8.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.ui.components.SectionCard
import de.felixneumann.hydr8m8.ui.components.SettingRow
import de.felixneumann.hydr8m8.ui.theme.HydrTheme
import java.time.LocalDate

/** Export and import of all data as a file the user chooses (no permissions needed). */
@Composable
fun BackupSection(
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let(onExport)
        }
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImport) }
    SectionCard(modifier = modifier, title = stringResource(R.string.section_backup)) {
        SettingRow(
            stringResource(R.string.backup_export),
            "›",
            { exportLauncher.launch("Hydr8M8-backup-${LocalDate.now()}.json") },
            supporting = stringResource(R.string.backup_export_hint),
        )
        SettingRow(
            stringResource(R.string.backup_import),
            "›",
            { importLauncher.launch(arrayOf("*/*")) },
            supporting = stringResource(R.string.backup_import_hint),
        )
        Text(
            stringResource(R.string.backup_cloud_hint),
            fontSize = 12.sp,
            color = HydrTheme.colors.muted,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
