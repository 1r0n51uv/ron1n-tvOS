package it.ron1n.tvos

import android.content.Context
import it.ron1n.tvos.core.device.AudioSupport
import it.ron1n.tvos.core.device.DeviceType
import it.ron1n.tvos.core.device.VideoSupport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonConfiguration
import kotlinx.serialization.modules.SerializersModule
import okhttp3.OkHttpClient
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.module
import org.koin.test.verify.verify

/** Il grafo Koin si costruisce: ogni dipendenza ha una definizione (ADR 0005). */
@OptIn(KoinExperimentalAPI::class)
class KoinGraphTest {

    @Test fun `il grafo di tutti i moduli è completo`() {
        module { includes(allModules) }.verify(
            extraTypes = listOf(
                // Fornito da androidContext() all'avvio.
                Context::class,
                // Tipi costruiti a mano dentro le definizioni, non presi dal grafo.
                String::class, Int::class, Long::class, List::class, java.io.File::class,
                kotlin.jvm.functions.Function0::class, kotlin.jvm.functions.Function1::class,
                DeviceType::class, VideoSupport::class, AudioSupport::class,
                OkHttpClient.Builder::class, JsonConfiguration::class, SerializersModule::class,
                Json::class, it.ron1n.tvos.plugins.PluginRuntime::class,
            ),
        )
    }
}
