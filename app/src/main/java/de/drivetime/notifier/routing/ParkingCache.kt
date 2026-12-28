package de.drivetime.notifier.routing

internal data class ParkingKey(val lat: Double, val lon: Double, val options: ParkingSearchOptions,
                               val fingerprints: List<String>)

internal class ParkingCache(private val now: () -> Long = { System.nanoTime() / 1000000 }) {
    private val entries = linkedMapOf<ParkingKey, Pair<Long,List<RoutePoi>>>()

    @Synchronized fun save(key: ParkingKey, results: List<RoutePoi>) {
        entries.remove(key)
        entries[key] = now() to results.toList()
        if (entries.size > 8) entries.remove(entries.keys.first())
    }

    @Synchronized fun find(key: ParkingKey, fallback: Boolean = false): List<RoutePoi>? {
        val (time, results) = entries[key] ?: return null
        val age = now() - time
        if (age !in 0L until 3600000L) {
            entries.remove(key)
            return null
        }
        return results.takeIf { fallback || age < 600000L }
    }
}
