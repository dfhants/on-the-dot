package com.onthedot

import com.onthedot.domain.Preset

object SampleTrips {
    val stockwell = Preset(
        id = "trip:940GZZLUSKW:940GZZLUMGT",
        stationId = "940GZZLUSKW",
        stationName = "Stockwell",
        lat = 51.472184,
        lon = -0.122644,
        destinationId = "940GZZLUMGT",
        destinationName = "Moorgate",
        lineIds = listOf("northern"),
        stationLineIds = listOf("northern", "victoria"),
    )
    val stockwellVictoria = stockwell.copy(
        id = "trip:940GZZLUSKW:940GZZLUEUS",
        destinationId = "940GZZLUEUS",
        destinationName = "Euston",
        lineIds = listOf("victoria"),
    )
    val barbican = Preset(
        id = "trip:940GZZLUBBN:940GZZLUKSX",
        stationId = "940GZZLUBBN",
        stationName = "Barbican",
        lat = 51.520275,
        lon = -0.097993,
        destinationId = "940GZZLUKSX",
        destinationName = "King's Cross St. Pancras",
        lineIds = listOf("circle", "hammersmith-city", "metropolitan"),
        stationLineIds = listOf("circle", "hammersmith-city", "metropolitan"),
    )
}
