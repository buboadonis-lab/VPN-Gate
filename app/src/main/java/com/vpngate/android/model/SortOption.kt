package com.vpngate.android.model

enum class SortOption(val label: String, val description: String) {
    BENCHMARK_SCORE(
        "Best Benchmark",
        "Ranked by tested speed retention & latency vs your connection"
    ),
    SESSIONS_AND_QUALITY(
        "Sessions & Quality",
        "Sorted by active VPN sessions & VPN Gate line quality"
    ),
    LOWEST_PING(
        "Lowest Ping",
        "Sorted by lowest measured or reported latency"
    ),
    HIGHEST_SPEED(
        "Fastest Speed",
        "Sorted by highest throughput"
    ),
    MOST_SESSIONS(
        "Most Sessions",
        "Sorted by active VPN sessions count"
    )
}
