package com.scm.party

internal fun checkConnectionPolicy(): Int {
    var count = 0
    fun verify(value: Boolean) { check(value); count++ }
    verify(dashboardFailure(401) == ConnectionState.SIGNED_OUT)
    verify(dashboardFailure(403) == ConnectionState.FORBIDDEN)
    verify(dashboardFailure(409) == ConnectionState.PAIRING)
    verify(dashboardFailure(429) == ConnectionState.THROTTLED)
    for (status in listOf(408, 425, 500, 502, 503, 504, 599)) verify(dashboardFailure(status) == ConnectionState.RETRY)
    for (status in listOf(302, 400, 404, 422)) verify(dashboardFailure(status) == ConnectionState.UNAVAILABLE)
    verify(refreshInterval(ConnectionState.ONLINE, 0) == 30_000L)
    verify(refreshInterval(ConnectionState.PAIRING, 9) == 5_000L)
    verify(refreshInterval(ConnectionState.CHECKING, 0) == 5_000L)
    for ((failure, ms) in listOf(0 to 5000L, 1 to 5000L, 2 to 10000L, 3 to 20000L, 4 to 40000L, 5 to 60000L, 100 to 60000L)) verify(refreshInterval(ConnectionState.RETRY, failure) == ms)
    verify(refreshInterval(ConnectionState.THROTTLED, 0) == 60000L)
    for (state in listOf(ConnectionState.SIGNED_OUT, ConnectionState.FORBIDDEN, ConnectionState.SECURITY, ConnectionState.UNAVAILABLE)) verify(refreshInterval(state, 0) == null)
    for (state in ConnectionState.entries) verify(connectionMessage(state).isNotBlank())
    return count
}
