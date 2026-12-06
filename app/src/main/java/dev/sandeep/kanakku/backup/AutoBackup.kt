package dev.sandeep.kanakku.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dev.sandeep.kanakku.AppContainer
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Backup
import dev.sandeep.kanakku.data.BackupEvery
import dev.sandeep.kanakku.work.Jobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Automatic backups to a phone folder and to Google Drive. Data only: photos and voice clips stay on the phone. */
object AutoBackup {
    const val KEEP = 10
    const val LOCAL = "local"
    const val DRIVE = "drive"
    private val NAME_RE = Regex("^kanakku-\\d{4}-\\d{2}-\\d{2}-\\d{6}\\.json$")

    fun fileName(now: LocalDateTime = LocalDateTime.now()) = "kanakku-" + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + ".json"

    /** Names to delete so only the newest [keep] automatic backups stay. Other files are never touched. */
    fun toPrune(names: List<String>, keep: Int = KEEP): List<String> =
        names.filter { NAME_RE.matches(it) }.sortedDescending().drop(keep)

    // ------------------------------------------------------------ scheduling

    fun schedule(c: Context, target: String, every: BackupEvery) {
        val wm = WorkManager.getInstance(c)
        val name = "backup-$target"
        if (every == BackupEvery.OFF) { wm.cancelUniqueWork(name); return }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(every.hours, TimeUnit.HOURS)
            .setInputData(workDataOf("target" to target))
            .setConstraints(constraints(target))
            .build()
        // UPDATE: a new interval replaces the old one.
        wm.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(c: Context, target: String) {
        WorkManager.getInstance(c).enqueueUniqueWork("backup-$target-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<BackupWorker>().setInputData(workDataOf("target" to target)).setConstraints(constraints(target)).build())
    }

    private fun constraints(target: String) = Constraints.Builder()
        .setRequiredNetworkType(if (target == DRIVE) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build()

    private fun stamp() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))

    // ------------------------------------------------------------ running

    /** Runs one backup and records how it went for Settings. */
    suspend fun run(app: AppContainer, target: String) {
        val drive = target == DRIVE
        try {
            val bytes = Backup.encode(app.settings.current().let { s -> Backup.snapshot(app.db, s.creditLimitTotal, s.defaultAccountId) })
            val where = if (drive) toDrive(app, bytes) else toFolder(app, bytes)
            app.settings.setLastBackup(drive, "${stamp()} · saved to $where")
        } catch (e: NeedsSignIn) {
            app.settings.setLastBackup(drive, "${stamp()} · failed: Google Drive needs you to connect again")
            Jobs.notifyBackup(app.context, "Reconnect Google Drive", "Kanakku couldn't back up to Drive. Open Settings › Automatic backups and connect again.")
        } catch (e: Exception) {
            app.settings.setLastBackup(drive, "${stamp()} · failed: ${e.message ?: e.javaClass.simpleName}")
            if (e is IOException) throw e // let WorkManager retry network trouble
        }
    }

    private suspend fun toFolder(app: AppContainer, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val tree = Uri.parse(app.settings.current().localFolder ?: error("Pick a folder first"))
        val cr = app.context.contentResolver
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
        val doc = DocumentsContract.createDocument(cr, parent, "application/json", fileName())
            ?: error("Couldn't create a file in that folder. Pick it again.")
        cr.openOutputStream(doc, "wt")!!.use { it.write(bytes) }
        // Keep the newest few.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val found = mutableMapOf<String, String>()
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) found[c.getString(1)] = c.getString(0)
        }
        toPrune(found.keys.toList()).forEach { n ->
            runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, found[n])) }
        }
        folderLabel(tree.toString())
    }

    /** "primary:Documents/Kanakku" → "Documents/Kanakku". */
    fun folderLabel(tree: String): String = runCatching {
        DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifBlank { "the phone's storage" }
    }.getOrDefault("the folder")

    private suspend fun toDrive(app: AppContainer, bytes: ByteArray): String {
        val token = token(app.context) ?: throw NeedsSignIn()
        val drive = DriveApi(token)
        return withContext(Dispatchers.IO) {
            val folder = drive.folder(app.settings.current().driveFolderId)
            app.settings.setDriveFolderId(folder)
            drive.upload(folder, fileName(), bytes)
            val files = drive.list(folder)
            toPrune(files.map { it.second }).forEach { n -> files.filter { it.second == n }.forEach { drive.delete(it.first) } }
            "Google Drive › ${DriveApi.FOLDER}"
        }
    }

    // ------------------------------------------------------------ Google sign-in

    class NeedsSignIn : Exception("Google Drive needs you to connect again")

    private const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"

    fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE))).build()

    /** An access token without any screen, or null when Google needs the person to agree again. */
    suspend fun token(c: Context): String? {
        val r = Identity.getAuthorizationClient(c).authorize(request()).await()
        return if (r.hasResolution()) null else r.accessToken
    }

    suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    /** After the consent screen. */
    fun resultFrom(c: Context, data: android.content.Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(data)
}

/** The bits of the Drive v3 REST API Kanakku needs. With the drive.file scope it only sees files it made. */
class DriveApi(private val token: String) {
    companion object { const val FOLDER = "Kanakku backups" }
    private val http = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://www.googleapis.com/drive/v3"

    private fun call(req: Request.Builder): JsonObject {
        http.newCall(req.header("Authorization", "Bearer $token").build()).execute().use { r ->
            val body = r.body.string()
            if (r.code == 401) throw AutoBackup.NeedsSignIn()
            if (!r.isSuccessful) throw IOException("Drive said ${r.code}: ${body.take(200)}")
            return if (body.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(body).jsonObject
        }
    }

    fun email(): String? = runCatching {
        call(Request.Builder().url("$base/about?fields=user(emailAddress)"))["user"]?.jsonObject?.get("emailAddress")?.jsonPrimitive?.content
    }.getOrNull()

    /** The backups folder: the saved id if it's still there, else found by name, else made. */
    fun folder(saved: String?): String {
        if (saved != null) {
            val ok = runCatching {
                call(Request.Builder().url("$base/files/$saved?fields=id,trashed"))["trashed"]?.jsonPrimitive?.content != "true"
            }.getOrDefault(false)
            if (ok) return saved
        }
        val q = "name='$FOLDER' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val found = call(Request.Builder().url("$base/files?spaces=drive&fields=files(id)&q=" + Uri.encode(q)))["files"]?.jsonArray
        found?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content?.let { return it }
        val meta = """{"name":"$FOLDER","mimeType":"application/vnd.google-apps.folder"}"""
        return call(Request.Builder().url("$base/files?fields=id").post(meta.toRequestBody("application/json".toMediaType())))["id"]!!.jsonPrimitive.content
    }

    fun upload(folder: String, name: String, bytes: ByteArray) {
        val meta = """{"name":"$name","parents":["$folder"],"mimeType":"application/json"}"""
        val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(bytes.toRequestBody("application/json".toMediaType()))
            .build()
        call(Request.Builder().url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id").post(body))
    }

    /** (id, name) of the files in [folder]. */
    fun list(folder: String): List<Pair<String, String>> {
        val q = "'$folder' in parents and trashed=false"
        return call(Request.Builder().url("$base/files?spaces=drive&pageSize=200&fields=files(id,name)&q=" + Uri.encode(q)))["files"]?.jsonArray
            ?.map { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["name"]!!.jsonPrimitive.content }.orEmpty()
    }

    fun delete(id: String) {
        http.newCall(Request.Builder().url("$base/files/$id").delete().header("Authorization", "Bearer $token").build()).execute().close()
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val target = inputData.getString("target") ?: return Result.failure()
        return try {
            AutoBackup.run(applicationContext.app, target)
            Result.success()
        } catch (e: IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }
}
