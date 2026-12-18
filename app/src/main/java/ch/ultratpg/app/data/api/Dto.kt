package ch.ultratpg.app.data.api

import kotlinx.serialization.Serializable

// Objets renvoyés par https://transport.opendata.ch/docs.html
// Tout est nullable : l'API omet souvent des champs.

@Serializable
data class CoordinateDto(val x: Double? = null, val y: Double? = null)

@Serializable
data class LocationDto(
    val id: String? = null,
    val name: String? = null,
    val type: String? = null,
    val coordinate: CoordinateDto? = null,
    val distance: Double? = null,
)

@Serializable
data class LocationsResponse(val stations: List<LocationDto> = emptyList())

@Serializable
data class PrognosisDto(
    val platform: String? = null,
    val departure: String? = null,
    val arrival: String? = null,
)

@Serializable
data class StopDto(
    val station: LocationDto? = null,
    val arrival: String? = null,
    val arrivalTimestamp: Long? = null,
    val departure: String? = null,
    val departureTimestamp: Long? = null,
    val delay: Int? = null,
    val platform: String? = null,
    val prognosis: PrognosisDto? = null,
)

@Serializable
data class TripRefDto(val id: String? = null, val date: String? = null)

@Serializable
data class JourneyDto(
    val stop: StopDto? = null,
    val name: String? = null,
    val category: String? = null,
    val categoryCode: Int? = null,
    val number: String? = null,
    val operator: String? = null,
    val to: String? = null,
    val passList: List<StopDto> = emptyList(),
    val trip: TripRefDto? = null,
    val cancelled: Boolean? = null,
)

@Serializable
data class StationboardResponse(
    val station: LocationDto? = null,
    val stationboard: List<JourneyDto> = emptyList(),
)

@Serializable
data class TripsResponse(val trips: List<JourneyDto> = emptyList())

@Serializable
data class WalkDto(val duration: Int? = null)

@Serializable
data class SectionDto(
    val journey: JourneyDto? = null,
    val walk: WalkDto? = null,
    val departure: StopDto? = null,
    val arrival: StopDto? = null,
)

@Serializable
data class ConnectionDto(
    val from: StopDto? = null,
    val to: StopDto? = null,
    val duration: String? = null,
    val products: List<String> = emptyList(),
    val sections: List<SectionDto> = emptyList(),
)

@Serializable
data class ConnectionsResponse(val connections: List<ConnectionDto> = emptyList())
