package com.anyfilm.app.data.network

import com.anyfilm.app.data.AppStorage

/** True when the active connection is cellular (used by the "Auto" quality). */
expect fun isCellularNetwork(): Boolean

/**
 * AppStorage key shared with the DNS picker in Profile. Values are
 * [DohProvider.name]; unknown values are ignored.
 */
const val DOH_PROVIDER_STORAGE_KEY = "pref_dns"

/** Every DNS provider Profile can offer, including the [DohProvider.Off] switch. */
val dnsProviders: List<DohProvider> get() = DohProvider.entries

/** Saved provider choice, or null when nothing valid was stored yet. */
fun savedDohProviderOrNull(): DohProvider? =
    DohProvider.fromName(AppStorage.getString(DOH_PROVIDER_STORAGE_KEY))

/** Saved provider choice used by the network layer, defaulting to Cloudflare. */
fun savedDohProvider(): DohProvider = savedDohProviderOrNull() ?: DohProvider.Cloudflare

/** Persists [provider] so the proxy and the next launch use it. */
fun saveDohProvider(provider: DohProvider) {
    AppStorage.putString(DOH_PROVIDER_STORAGE_KEY, provider.name)
}

/** Drops the saved choice and restores the default provider. */
fun clearDohProvider() {
    AppStorage.remove(DOH_PROVIDER_STORAGE_KEY)
}
