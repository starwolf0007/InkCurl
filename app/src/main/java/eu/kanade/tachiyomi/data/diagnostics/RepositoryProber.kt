package eu.kanade.tachiyomi.data.diagnostics

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import mihon.domain.extension.interactor.GetExtensionStores
import mihon.domain.extension.model.ExtensionStore
import okhttp3.Request
import tachiyomi.domain.diagnostics.DiagnosticRedactor
import tachiyomi.domain.diagnostics.RepositoryFact

/**
 * Connectivity check for configured extension repositories — the "Check
 * repositories" action of the App Diagnostics hub. A store counts as
 * reachable when its index URL answers with any HTTP response (the check is
 * about connectivity, not index validity); failures and timeouts count as
 * unreachable for this probe only — never as proof a repository is gone.
 * Probes run on the hardened probe client (see
 * [SourceHealthProber.probeClientFrom]): no HTTP cache, so a fresh cached
 * index response cannot fake reachability, and no Cloudflare interceptor,
 * so a challenge response counts as the HTTP answer it is instead of
 * triggering a WebView bypass attempt with its own longer latch wait.
 * Targets are only ever exposed sanitized. Local, user-triggered, no
 * telemetry.
 */
@Inject
@SingleIn(AppScope::class)
class RepositoryProber(
    private val networkHelper: NetworkHelper,
    private val getExtensionStores: GetExtensionStores,
) {

    suspend fun probeRepositories(): List<RepositoryFact> {
        val stores = getExtensionStores.get()
        if (stores.isEmpty()) return emptyList()
        val client = SourceHealthProber.probeClientFrom(
            networkHelper.client,
            PROBE_TIMEOUT_SECONDS * 1000L,
        )
        // awaitAll preserves store order.
        return coroutineScope {
            stores.map { store ->
                async(Dispatchers.IO) { probe(client, store) }
            }.awaitAll()
        }.map { (store, reachable) ->
            RepositoryFact(
                name = store.name,
                sanitizedTarget = DiagnosticRedactor.sanitizeUrlTarget(store.indexUrl),
                reachable = reachable,
            )
        }
    }

    private fun probe(client: okhttp3.OkHttpClient, store: ExtensionStore): Pair<ExtensionStore, Boolean> {
        return store to try {
            val request = Request.Builder().url(store.indexUrl).get().build()
            client.newCall(request).execute().use { response ->
                // Any HTTP answer proves connectivity; drain nothing.
                response.code in 100..599
            }
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val PROBE_TIMEOUT_SECONDS = 10L
    }
}
