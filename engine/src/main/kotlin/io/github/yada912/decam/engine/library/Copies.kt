package io.github.yada912.decam.engine.library

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import io.github.yada912.decam.core.library.DriveException
import io.github.yada912.decam.core.library.DriveUpload
import io.github.yada912.decam.core.library.LibraryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Where copies of new photos go by themselves. Nothing is copied from the start. */
data class CopySettings(val folder: String = "", val drive: Boolean = false, val wifiOnly: Boolean = true, val videos: Boolean = false)

data class CopyState(val waiting: Int = 0, val inDrive: Int = 0, val failed: Int = 0, val error: String? = null, val signIn: Boolean = false)

/**
 * Copies finished files to a folder or to Google Drive, after they are safe in the gallery. The list is kept on
 * disk and the work is an Android job, so it survives the app and waits for the right network. Nothing is loaded
 * into memory whole.
 */
class Copies internal constructor(private val context: Context, private val store: LibraryStore) {
    private val running = HashSet<String>()

    @Volatile
    var settings = CopySettings()
        private set

    private val _state = MutableStateFlow(CopyState())
    val state: StateFlow<CopyState> = _state.asStateFlow()

    fun configure(value: CopySettings) {
        val before = settings
        settings = value
        // A waiting job keeps the network it was given, so it has to be made again.
        if (before.wifiOnly != value.wifiOnly || before == CopySettings()) work { schedule(DRIVE); schedule(FOLDER) }
    }

    private fun work(block: () -> Unit) {
        CoroutineScope(Dispatchers.IO).launch { runCatching(block); refresh() }
    }

    /** Called for each file that the app has finished. It must never spoil the saving. */
    internal fun saved(uri: Uri, name: String, mime: String) {
        val s = settings
        if (!mime.startsWith("image/") && !s.videos) return
        runCatching {
            if (s.folder.isNotEmpty()) add(uri.toString(), name, mime, FOLDER, s.folder)
            if (s.drive) add(uri.toString(), name, mime, DRIVE, "")
        }
        refresh()
    }

    /** Sends chosen files to Drive and says how many were not there yet. */
    suspend fun toDrive(items: List<LibraryItem>): Int = withContext(Dispatchers.IO) {
        items.count { add(it.uri, it.name, it.mime, DRIVE, "") }.also { refresh() }
    }

    private fun add(uri: String, name: String, mime: String, target: String, place: String): Boolean = synchronized(running) {
        val new = store.add(uri, name, mime, target, place)
        // Making a job again would stop the one that runs, and that one looks for new files itself.
        if (new && target !in running) schedule(target)
        new
    }

    private fun schedule(target: String) = synchronized(running) {
        if (target in running || store.next(target) == null) return@synchronized
        val job = JobInfo.Builder(if (target == DRIVE) DRIVE_JOB else FOLDER_JOB, ComponentName(context, CopyJob::class.java))
        if (target == DRIVE) job.setRequiredNetworkType(if (settings.wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY) else job.setOverrideDeadline(0)
        context.getSystemService(JobScheduler::class.java).schedule(job.build())
    }

    fun retry() = work {
        store.retry()
        _state.value = _state.value.copy(signIn = false)
        schedule(DRIVE)
        schedule(FOLDER)
    }

    /** Forgets what was still on its way to [target]. */
    fun drop(target: String) = work { store.dropWaiting(target) }

    fun refresh() {
        runCatching {
            _state.value = CopyState(
                store.count(DRIVE, LibraryStore.WAITING) + store.count(FOLDER, LibraryStore.WAITING), store.count(DRIVE, LibraryStore.DONE),
                store.count(DRIVE, LibraryStore.FAILED) + store.count(FOLDER, LibraryStore.FAILED), store.lastError(), _state.value.signIn,
            )
        }
    }

    /** Works through the list. True means that it should be tried again later. */
    internal fun run(target: String, stopped: () -> Boolean, drive: () -> DriveUpload? = ::connect): Boolean {
        synchronized(running) { if (!running.add(target)) return false }
        var folder: String? = null
        var upload: DriveUpload? = null
        try {
            while (true) {
                if (stopped()) return true
                val copy = synchronized(running) { store.next(target).also { if (it == null) running -= target } } ?: return false
                try {
                    if (target == FOLDER) toFolder(copy) else {
                        val d = upload ?: drive()?.also { upload = it } ?: return false
                        val into = folder ?: d.folder("de-cam").also { folder = it }
                        send(d, copy, into, stopped)
                    }
                    store.done(copy.id)
                } catch (e: DriveException) {
                    if (e.signIn) {
                        _state.value = _state.value.copy(signIn = true)
                        return false
                    }
                    if (e.again) return true
                    store.failed(copy.id, e.message!!)
                } catch (_: FileNotFoundException) {
                    store.forget(copy.id) // The photo was removed before its turn.
                } catch (e: IOException) {
                    if (target == DRIVE) return true // The connection broke.
                    store.failed(copy.id, "The folder for copies did not take a file. ${e.message.orEmpty()}")
                } catch (e: RuntimeException) {
                    store.failed(copy.id, if (target == FOLDER) "The folder for copies cannot be reached. Choose it again" else "A file could not be read")
                }
                refresh()
            }
        } finally {
            synchronized(running) { running -= target }
            refresh()
        }
    }

    private fun connect(): DriveUpload? = when (val a = DriveAccess.now(context)) {
        is DriveAnswer.Ready -> {
            _state.value = _state.value.copy(signIn = false)
            // Google may hand out a key that was taken back meanwhile. Asking for the folder shows it.
            val first = DriveUpload(a.token)
            try {
                first.folder("de-cam")
                first
            } catch (e: DriveException) {
                if (!e.signIn) throw e
                DriveAccess.drop(context, a.token)
                (DriveAccess.now(context) as? DriveAnswer.Ready)?.let { DriveUpload(it.token) } ?: throw e
            }
        }
        is DriveAnswer.Ask -> throw DriveException("Sign in to Google Drive again", again = false, signIn = true)
        is DriveAnswer.Problem -> throw DriveException(a.message, again = true)
    }

    private fun send(d: DriveUpload, copy: LibraryStore.Copy, folder: String, stopped: () -> Boolean) {
        val uri = Uri.parse(copy.uri)
        val size = (context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(copy.uri)).use { it.statSize }
        var session = copy.session
        repeat(2) {
            val address = session ?: d.begin(copy.name, copy.mime, size, folder).also { store.session(copy.id, it) }
            val open = { at: Long ->
                val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(copy.uri)
                android.os.ParcelFileDescriptor.AutoCloseInputStream(file).also { (it as FileInputStream).channel.position(at) }
            }
            if (d.send(address, size, open, stopped)) return
            // Sessions end after a week. Then it starts from the beginning, once.
            store.session(copy.id, null)
            session = null
        }
        throw DriveException("Google Drive lost the upload", again = true)
    }

    private fun toFolder(copy: LibraryStore.Copy) {
        val tree = Uri.parse(copy.place)
        val resolver = context.contentResolver
        val input = resolver.openInputStream(Uri.parse(copy.uri)) ?: throw FileNotFoundException(copy.uri)
        input.use {
            val target = try {
                DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), copy.mime, copy.name)
            } catch (e: FileNotFoundException) {
                throw IOException("It may have been removed", e) // Not to be taken for a photo that is gone.
            } ?: throw IOException("It refused a new file")
            try {
                (resolver.openOutputStream(target, "w") ?: throw IOException("It cannot be written to")).use { out -> it.copyTo(out, 256 * 1024) }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, target) }
                throw if (e is FileNotFoundException) IOException(e) else e
            }
        }
    }

    companion object {
        const val FOLDER = "folder"
        const val DRIVE = "drive"
        internal const val FOLDER_JOB = 9121
        internal const val DRIVE_JOB = 9122

        @Volatile
        private var shared: Copies? = null
        fun get(context: Context) = shared ?: synchronized(this) { shared ?: context.applicationContext.let { Copies(it, LibraryStore.get(it)) }.also { shared = it } }

        internal fun label(target: String) = when (target) {
            FOLDER -> "Folder for copies"
            DRIVE -> "Google Drive"
            else -> null
        }
    }
}

/** Android starts this when there is something to copy and the network fits. */
class CopyJob : JobService() {
    private val stops = HashMap<Int, AtomicBoolean>()

    override fun onStartJob(params: JobParameters): Boolean {
        val stop = AtomicBoolean()
        stops[params.jobId] = stop
        CoroutineScope(Dispatchers.IO).launch {
            val again = runCatching { Copies.get(this@CopyJob).run(if (params.jobId == Copies.DRIVE_JOB) Copies.DRIVE else Copies.FOLDER, stop::get) }.getOrDefault(true)
            if (!stop.get()) jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stops.remove(params.jobId)?.set(true)
        return true
    }
}
