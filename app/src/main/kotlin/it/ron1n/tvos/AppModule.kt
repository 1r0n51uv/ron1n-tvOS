package it.ron1n.tvos

import it.ron1n.tvos.firetv.AdbKeeper
import it.ron1n.tvos.firetv.HomeKeeper
import it.ron1n.tvos.apps.AppsRepository
import it.ron1n.tvos.clips.ClipSource
import it.ron1n.tvos.clips.ClipsRepository
import it.ron1n.tvos.clips.YouTubeClips
import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.home.SavedHome
import it.ron1n.tvos.homepanel.HomePanelLink
import it.ron1n.tvos.iptv.EpgStore
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.XtreamClient
import it.ron1n.tvos.content.ContentRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.content.RecommendationsRepository
import it.ron1n.tvos.content.CatalogRows
import it.ron1n.tvos.content.SourcesRepository
import it.ron1n.tvos.content.UpcomingRepository
import it.ron1n.tvos.content.CalendarRepository
import it.ron1n.tvos.core.CACHED_HTTP
import it.ron1n.tvos.core.content.AniSkipClient
import it.ron1n.tvos.core.content.AnimeIds
import it.ron1n.tvos.core.content.Cinemeta
import it.ron1n.tvos.core.content.MetadataClient
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.nuvio.NuvioAccount
import it.ron1n.tvos.nuvio.NuvioLink
import it.ron1n.tvos.core.content.IntroDbClient
import it.ron1n.tvos.core.content.TheIntroDbClient
import it.ron1n.tvos.core.content.StremioAddonClient
import it.ron1n.tvos.core.content.TmdbClient
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.plugins.PluginConfig
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.SyncRepository
import it.ron1n.tvos.inputs.Inputs
import it.ron1n.tvos.update.AppUpdater
import it.ron1n.tvos.update.ReleaseChecker
import it.ron1n.tvos.update.UpdateCoordinator
import it.ron1n.tvos.widgets.FootballRepository
import it.ron1n.tvos.widgets.WeatherRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single { PluginConfig(BuildConfig.TMDB_API_KEY, BuildConfig.VERSION_NAME) }
    // La versione installata letta da Android, non la costante di BuildConfig (Kotlin la copia nelle classi: con una build
    // incrementale poteva restare quella di prima, e l'app proponeva di aggiornare alla versione che aveva già).
    single { ReleaseChecker(get(), get(), runCatching { androidContext().packageManager.getPackageInfo(androidContext().packageName, 0).versionName }.getOrNull() ?: BuildConfig.VERSION_NAME) }
    single { AppUpdater(androidContext(), get(), get(), get()) }
    single { UpdateCoordinator(get(), get()) }
    single { AppSettings(androidContext(), get()) }
    single { HomeKeeper(androidContext(), get(), get()) }
    single { AdbKeeper(androidContext(), get(), get(), get(), get()) }
    single { PlaybackPositions(androidContext(), get()) }
    single { AppsRepository(androidContext(), get()) }
    single { Inputs(androidContext(), get()) }
    single { WeatherRepository(androidContext(), get(), get(), get()) }
    single { FootballRepository(androidContext(), get(), get(), get()) }
    // La fonte degli highlights (ADR 0045): per cambiarla basta un'altra ClipSource qui.
    single<ClipSource> { YouTubeClips(get(), get()) }
    single { ClipsRepository(get()) }
    single { TmdbClient(get(CACHED_HTTP), get(), BuildConfig.TMDB_API_KEY) }
    // Schede, ricerca e uscite (ADR 0050): prima l'addon ron1n Metadata, poi TMDB.
    single {
        val addons = get<AddonRepository>(); val cinemeta = get<Cinemeta>(); val log = get<RotatingLog>()
        MetadataClient(get(), get(), get(), addons::metadataBase, cinemeta::remember, { log.w("Metadata", it) })
    }
    single { StremioAddonClient(get(), get()) }
    single { IntroDbClient(get(), get(), BuildConfig.INTRODB_API_URL) }
    single { TheIntroDbClient(get(), get()) }
    single { val log = get<RotatingLog>(); AnimeIds(get(), get(), java.io.File(androidContext().filesDir, "anime-ids.tsv"), { log.w("Salti", it) }) }
    single { val log = get<RotatingLog>(); AniSkipClient(get(), get(), BuildConfig.TMDB_API_KEY, get(), { log.w("Salti", it) }) }
    single { Cinemeta(get(CACHED_HTTP), get()) }
    // Account Nuvio (ADR 0033): indirizzo e chiave pubblica del backend, da local.properties o dai secret della CI.
    single { NuvioAccount(get(), get(), BuildConfig.NUVIO_SUPABASE_URL, BuildConfig.NUVIO_SUPABASE_ANON_KEY) }
    single { NuvioLink(androidContext(), get(), get(), get(), get(), get(), get(), get(), get()) }
    // Pannello di casa (ADR 0051): cosa c'è nel player, per Home Assistant.
    single { HomePanelLink(androidContext(), get(), get()) }
    single { AddonRepository(androidContext(), get(), get(), get(), get()) }
    single { XtreamClient(get(), get(), java.io.File(androidContext().filesDir, "iptv")) }
    single { EpgStore(androidContext()) }
    single { IptvRepository(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { FavoritesRepository(androidContext(), get()) }
    single { UpcomingRepository(androidContext(), get(), get(), get(), get()) }
    single { CalendarRepository(androidContext(), get(), get(), get(), get(), get()) }
    single { SourcesRepository(get(), get(), get()) }
    single { SyncRepository(get(), get(), get(), get(), get(), get(), get()) }
    single { CatalogRows(androidContext(), get()) }
    single { RecommendationsRepository(androidContext(), get(), get(), get(), get(), get()) }
    single { ContentRepository(androidContext(), get(), get(), get()) }
    single { SavedHome(get(), get(), get(), get(), get(), get(), get(), get()) }
}
