package com.victormanuel.nozzlecast.ui.prints

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.BitmapFactory
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.LibraryFile
import com.victormanuel.nozzlecast.core.model.LibraryFolder
import com.victormanuel.nozzlecast.core.model.LibraryProject
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LibraryMode { FILES, PROJECTS }

/** UI-only state of the Library segment: which sub-tab, where in the folder tree, what was typed. */
class LibraryNav {
    var mode by mutableStateOf(LibraryMode.FILES)
    var trail by mutableStateOf<List<LibraryFolder>>(emptyList())
    var query by mutableStateOf("")
    val currentFolderId: Int? get() = trail.lastOrNull()?.id
}

/** The Library segment of Prints: the server's file manager (browse, print) and Projects. */
fun LazyListScope.libraryItems(
    state: AppState,
    nav: LibraryNav,
    onPrintFile: (LibraryFile) -> Unit,
    onOpenProject: (LibraryProject) -> Unit,
    appStore: AppStore,
) {
    item(key = "library-modes") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryChip(stringResource(R.string.library_files), nav.mode == LibraryMode.FILES) { nav.mode = LibraryMode.FILES }
            LibraryChip(stringResource(R.string.library_projects), nav.mode == LibraryMode.PROJECTS) { nav.mode = LibraryMode.PROJECTS }
        }
    }
    if (state.isShowingDemoData) {
        item(key = "library-demo") { LibraryMessage(stringResource(R.string.library_demo)) }
        return
    }
    item(key = "library-search") {
        OutlinedTextField(
            value = nav.query,
            onValueChange = { nav.query = it },
            singleLine = true,
            placeholder = { Text(stringResource(if (nav.mode == LibraryMode.PROJECTS) R.string.library_filter_projects else R.string.library_filter_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val q = nav.query.trim().lowercase()
    if (nav.mode == LibraryMode.FILES) {
        item(key = "library-breadcrumb") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item {
                    Text(
                        stringResource(R.string.library_root), color = NCColor.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { nav.trail = emptyList() }.padding(vertical = 4.dp),
                    )
                }
                items(nav.trail.size) { index ->
                    Text("›", color = NCColor.TextTertiary)
                    Text(
                        nav.trail[index].name, color = NCColor.AccentLight, fontSize = 13.sp, maxLines = 1,
                        modifier = Modifier.clickable { nav.trail = nav.trail.take(index + 1) }.padding(vertical = 4.dp),
                    )
                }
            }
        }
        val base = nav.currentFolderId?.let { LibraryFolder.find(it, state.libraryFolders)?.children } ?: state.libraryFolders
        val folders = if (q.isEmpty()) base else base.filter { it.name.lowercase().contains(q) }
        val files = if (q.isEmpty()) state.libraryFiles else state.libraryFiles.filter {
            it.displayName.lowercase().contains(q) || it.filename.lowercase().contains(q)
        }
        when {
            state.isLoadingLibrary && folders.isEmpty() && files.isEmpty() -> item(key = "library-loading") { LibraryLoading() }
            state.libraryLoadError != null && folders.isEmpty() && files.isEmpty() ->
                item(key = "library-error") { LibraryMessage(stringResource(R.string.library_load_error, state.libraryLoadError.orEmpty())) }
            folders.isEmpty() && files.isEmpty() -> item(key = "library-empty") { LibraryMessage(stringResource(R.string.library_empty_folder)) }
            else -> {
                items(folders, key = { "folder-${it.id}" }) { folder ->
                    GlassCard(modifier = Modifier.fillMaxWidth().clickable { nav.trail = nav.trail + folder; nav.query = "" }) {
                        Column {
                            Text(folder.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            val sub = buildList {
                                add(stringResource(R.string.library_file_count, folder.fileCount))
                                folder.projectName?.takeIf { it.isNotEmpty() }?.let { add(it) }
                            }
                            Text(sub.joinToString(" · "), fontSize = 12.sp, color = NCColor.TextSecondary)
                        }
                    }
                }
                items(files, key = { "file-${it.id}" }) { file -> LibraryFileRow(file, appStore) { onPrintFile(file) } }
            }
        }
    } else {
        val projects = if (q.isEmpty()) state.libraryProjects else state.libraryProjects.filter { it.name.lowercase().contains(q) }
        when {
            state.isLoadingLibrary && projects.isEmpty() -> item(key = "projects-loading") { LibraryLoading() }
            state.libraryLoadError != null && projects.isEmpty() ->
                item(key = "projects-error") { LibraryMessage(stringResource(R.string.library_load_error, state.libraryLoadError.orEmpty())) }
            projects.isEmpty() -> item(key = "projects-empty") { LibraryMessage(stringResource(R.string.library_no_projects)) }
            else -> items(projects, key = { "project-${it.id}" }) { project ->
                val accent = project.colorHex?.let { parseHexColor(it) } ?: NCColor.Accent
                GlassCard(modifier = Modifier.fillMaxWidth().clickable { onOpenProject(project) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                            Text(project.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(
                                project.status.replaceFirstChar { it.uppercase() }, fontSize = 11.sp, color = NCColor.TextSecondary,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(NCColor.WellAlt).padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        project.effectiveProgress?.let {
                            LinearProgressIndicator(progress = { it.toFloat() }, color = accent, modifier = Modifier.fillMaxWidth())
                        }
                        val parts = buildList {
                            val target = project.targetCount
                            add(
                                if (target != null && target > 0) stringResource(R.string.library_project_done_of, project.completedCount, target)
                                else stringResource(R.string.library_project_done, project.completedCount),
                            )
                            add(stringResource(R.string.library_project_prints, project.archiveCount))
                            if (project.queueCount > 0) add(stringResource(R.string.library_project_queued, project.queueCount))
                        }
                        Text(parts.joinToString(" · "), fontSize = 12.sp, color = NCColor.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = if (selected) NCColor.OnAccent else NCColor.TextSecondary,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) NCColor.Accent else NCColor.WellAlt)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun LibraryMessage(text: String) {
    GlassCard(modifier = Modifier.fillMaxWidth()) { Text(text, color = NCColor.TextSecondary) }
}

@Composable
private fun LibraryLoading() {
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = NCColor.AccentLight)
    }
}

@Composable
fun LibraryFileRow(file: LibraryFile, appStore: AppStore, onPrint: () -> Unit) {
    val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file.id) {
        value = appStore.libraryThumbnail(file.id)?.let { bytes ->
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        }
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(NCColor.WellAlt)) {
                thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(file.displayName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                val meta = buildList {
                    add(file.fileType.uppercase())
                    file.slicedForModel?.takeIf { it.isNotEmpty() }?.let { add(it) }
                    file.formattedDuration?.let { add(it) }
                    file.filamentUsedGrams?.takeIf { it > 0 }?.let { add("${it.toInt()} g") }
                }
                Text(meta.joinToString(" · "), fontSize = 12.sp, color = NCColor.TextSecondary, maxLines = 1)
            }
            if (file.isPrintable) {
                Text(
                    stringResource(R.string.library_print), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NCColor.OnAccent,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(NCColor.Accent).clickable(onClick = onPrint)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

/** A project's linked library files, each printable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectFilesSheet(
    project: LibraryProject,
    appStore: AppStore,
    onPrintFile: (LibraryFile) -> Unit,
    onDismiss: () -> Unit,
) {
    var files by remember { mutableStateOf<List<LibraryFile>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(project.id) {
        try {
            files = appStore.projectFiles(project.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e.message
            files = emptyList()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(project.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            project.description?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 13.sp, color = NCColor.TextSecondary) }
            when {
                files == null -> LibraryLoading()
                error != null -> Text(error!!, color = NCColor.StatusError, fontSize = 13.sp)
                files!!.isEmpty() -> Text(stringResource(R.string.library_project_no_files), color = NCColor.TextSecondary)
                else -> files!!.forEach { file -> LibraryFileRow(file, appStore) { onPrintFile(file) } }
            }
        }
    }
}
