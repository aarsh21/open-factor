package org.openfactor.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val TEMPLATE_MIME = "application/vnd.openfactor.template"

internal suspend fun templateShareIntent(context: Context, routine: Routine, catalog: Map<String, Exercise>, notes: Boolean): Intent =
    withContext(Dispatchers.IO) {
        val bytes = TemplateFile.encode(routine, catalog, notes)
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        folder.listFiles { f -> f.extension == "oftemplate" && f.lastModified() < System.currentTimeMillis() - 86_400_000L }
            ?.forEach { it.delete() }
        // A previous recipient's read grant must never give access to a later share.
        val file = File.createTempFile("OpenFactor-", ".oftemplate", folder)
        file.writeBytes(bytes)
        val label = routine.name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "Workout" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file, "Open Factor - $label.oftemplate")
        Intent(Intent.ACTION_SEND).setType(TEMPLATE_MIME).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }
    }

/** The activity's retained owner holds a pending request through setup, library loading and rotation. */
internal class TemplateInbox {
    class Request(val uri: Uri?) {
        // Once previewed, only these exact bytes may be accepted, even after the activity is rebuilt.
        var preview by mutableStateOf<SharedTemplate?>(null)
    }
    var pending by mutableStateOf<Request?>(null)
        private set

    fun accept(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> open(intent.data)
            Intent.ACTION_SEND -> open(runCatching {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            }.getOrNull())
        }
    }

    fun open(uri: Uri?) { pending = Request(uri?.takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() }) }
    fun close(request: Request) { if (pending === request) pending = null }
}

@Composable
internal fun IncomingTemplate(ctx: AppShellContext) {
    val inbox = ctx.vm.templateInbox
    val request = inbox.pending ?: return
    val context = LocalContext.current
    key(request) {
        var failed by remember { mutableStateOf(false) }
        fun close() = inbox.close(request)
        FullPage(::close) {
            // Start the read in the dialog's own composition, once it observes the result.
            // A fast second attachment can otherwise finish while that window is being created.
            LaunchedEffect(Unit) {
                if (request.preview != null) return@LaunchedEffect
                try {
                    request.preview = withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openInputStream(requireNotNull(request.uri))).use {
                            TemplateFile.read(it, ctx.vm.catalog, ctx.vm.equipmentCatalog.items)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            val ready = request.preview
            when {
                ready == null -> TemplateFileStatus(failed, ::close)
                else -> ReceiveTemplate(ready, ctx.data, ctx.exercises, ::close) { placement ->
                    var added: TemplateImport? = null
                    val saved = runPersistenceAction { added = ctx.vm.commands.addTemplate(ready, placement) }
                    val undo = added
                    when {
                        !saved -> "Couldn’t save the template. Free up storage and try again."
                        undo == null -> "The split or exercise library changed. Open the template again."
                        else -> {
                            close()
                            ctx.offerUndo(if (placement == null) "Template added" else "Added to day ${placement.day + 1}", undo::possible) {
                                runPersistenceAction { ctx.vm.commands.undoTemplateImport(undo) }
                            }
                            null
                        }
                    }
                }
            }
        }
    }
}
