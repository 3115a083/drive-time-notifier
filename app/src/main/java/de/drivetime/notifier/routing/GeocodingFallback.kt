package de.drivetime.notifier.routing

import kotlinx.coroutines.CancellationException

/** An empty response is not a successful lookup; try the remaining configured servers. */
internal suspend fun <T> firstNonEmptyLookup(endpoints:List<String>,lookup:suspend(String)->List<T>):List<T> {
    var failure:Exception?=null
    var answered=false
    for(endpoint in endpoints.distinct()) {
        try {
            val result=lookup(endpoint);answered=true
            if(result.isNotEmpty())return result
        }catch(e:CancellationException){throw e}catch(e:Exception){failure=e}
    }
    if(answered)return emptyList()
    throw failure?:IllegalStateException("No geocoder configured")
}
internal fun normalizedRoutingAddress(value:String)=value.replace(Regex("\\s+")," ").trim()
