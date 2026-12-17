package com.eillance.kaigiscript

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelInstaller
import com.eillance.kaigiscript.data.models.ModelStore
import com.eillance.kaigiscript.engine.NativeEngineFactory
import com.eillance.kaigiscript.history.MeetingDatabase
import com.eillance.kaigiscript.history.MeetingRepository
import com.eillance.kaigiscript.models.ModelManager
import com.eillance.kaigiscript.session.MeetingSessionController
import com.eillance.kaigiscript.settings.AppSettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.TimeUnit

class AppGraph(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settingsStore = AppSettingsStore(
        context.getSharedPreferences("kaigi_script_settings", Context.MODE_PRIVATE),
    )

    val catalog: ModelCatalog = context.assets.open("models/catalog.json").bufferedReader().use {
        ModelCatalog.parse(it.readText())
    }

    val modelStore = ModelStore(context.noBackupFilesDir.toPath().resolve("models"))

    private val httpClient = HttpClient(OkHttp) {
        engine {
            config {
                connectTimeout(30, TimeUnit.SECONDS)
                readTimeout(60, TimeUnit.SECONDS)
            }
        }
    }

    val modelManager = ModelManager(
        catalog = catalog,
        store = modelStore,
        installer = ModelInstaller(httpClient, modelStore),
        scope = appScope,
    )

    val database: MeetingDatabase = Room.databaseBuilder(
        context.applicationContext,
        MeetingDatabase::class.java,
        "kaigi-script.db",
    ).build()

    val meetingRepository = MeetingRepository(database.meetingDao())

    val sessionController = MeetingSessionController(
        context = context.applicationContext,
        catalog = catalog,
        settingsStore = settingsStore,
        repository = meetingRepository,
        engineFactory = NativeEngineFactory(modelStore),
        scope = appScope,
    )
}

class KaigiScriptApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

val Context.kaigiGraph: AppGraph
    get() = (applicationContext as KaigiScriptApp).graph
