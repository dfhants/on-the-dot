package com.tubetimes.domain

object Lines {
    private val names = mapOf(
        "bakerloo" to "Bakerloo",
        "central" to "Central",
        "circle" to "Circle",
        "district" to "District",
        "hammersmith-city" to "Hammersmith & City",
        "jubilee" to "Jubilee",
        "metropolitan" to "Metropolitan",
        "northern" to "Northern",
        "piccadilly" to "Piccadilly",
        "victoria" to "Victoria",
        "waterloo-city" to "Waterloo & City",
    )

    /** TfL line colours (ARGB). */
    private val colours = mapOf(
        "bakerloo" to 0xFFB36305,
        "central" to 0xFFE32017,
        "circle" to 0xFFFFD300,
        "district" to 0xFF00782A,
        "hammersmith-city" to 0xFFF3A9BB,
        "jubilee" to 0xFFA0A5A9,
        "metropolitan" to 0xFF9B0056,
        "northern" to 0xFF000000,
        "piccadilly" to 0xFF003688,
        "victoria" to 0xFF0098D4,
        "waterloo-city" to 0xFF95CDBA,
    )

    fun name(id: String): String =
        names[id] ?: id.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    fun colour(id: String): Long = colours[id] ?: 0xFF666666

    fun shortStationName(name: String): String =
        name.removeSuffix(" Underground Station").removeSuffix(" (Underground)").trim()
}
