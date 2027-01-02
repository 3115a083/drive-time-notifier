package de.drivetime.notifier.routing

import android.content.Context
import de.drivetime.notifier.data.LimitPeriod
import de.drivetime.notifier.data.RoutingProvider
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

class RequestBudgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("provider_request_budget", Context.MODE_PRIVATE)

    private companion object { val lock = Any() }
    fun consume(provider: RoutingProvider, cap: Int, period: LimitPeriod, count: Int = 1) =
        reserve(provider.id, cap, period, count, if(provider==RoutingProvider.GOOGLE) "routes_pro" else "routing")

    fun reserve(platform:String, cap:Int, period:LimitPeriod, count:Int=1, product:String, productCap:Int=cap) = synchronized(lock) {
        require(count>0 && cap>0 && productCap>0)
        check(prefs.getLong("$platform:$product:until",0)<=System.currentTimeMillis())
        val bucket = bucket(period)
        val prefix = "${platform}_${period.id}"
        val bucketKey = "${prefix}_bucket"
        val countKey = "${prefix}_count"
        val storedBucket = prefs.getString(bucketKey, null)
        val used = if (storedBucket == bucket) prefs.getInt(countKey, 0) else 0
        val sku = "${prefix}_$product"
        val current = if(prefs.getString("$sku:period",null)==bucket) prefs.getInt("$sku:used",0) else 0
        if (count > cap-used || count > productCap-current) {
            error("Request cap reached for $platform: $cap ${period.id}.")
        }
        check(prefs.edit().putString(bucketKey, bucket).putInt(countKey, used + count)
            .putString("$sku:period",bucket).putInt("$sku:used",current+count).commit())
    }

    fun cooldown(platform:String,product:String,seconds:Long) = synchronized(lock) {
        val key="$platform:$product:until"
        prefs.edit().putLong(key,maxOf(prefs.getLong(key,0),System.currentTimeMillis()+seconds.coerceIn(1,604800)*1000)).apply()
    }

    fun used(platform:String,period:LimitPeriod):Int = synchronized(lock) {
        val prefix=platform+"_"+period.id
        if(prefs.getString(prefix+"_bucket",null)==bucket(period))prefs.getInt(prefix+"_count",0) else 0
    }

    fun used(provider: RoutingProvider, period: LimitPeriod): Int {
        val bucket = bucket(period)
        val prefix = "${provider.id}_${period.id}"
        return if (prefs.getString("${prefix}_bucket", null) == bucket) {
            prefs.getInt("${prefix}_count", 0)
        } else 0
    }

    private fun bucket(period: LimitPeriod): String = when (period) {
        LimitPeriod.DAILY -> LocalDate.now().toString()
        LimitPeriod.WEEKLY -> LocalDate.now()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toString()
        LimitPeriod.MONTHLY -> YearMonth.now().toString()
    }
}
