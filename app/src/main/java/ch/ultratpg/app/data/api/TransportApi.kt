package ch.ultratpg.app.data.api

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface TransportApi {

    @GET("locations")
    suspend fun locationsByQuery(
        @Query("query") query: String,
        @Query("type") type: String = "station",
    ): LocationsResponse

    @GET("locations")
    suspend fun locationsNear(
        @Query("x") lat: Double,
        @Query("y") lon: Double,
        @Query("type") type: String = "station",
    ): LocationsResponse

    @GET("stationboard")
    suspend fun stationboard(
        @Query("id") id: String,
        @Query("limit") limit: Int = 30,
        @Query("showCancelled") showCancelled: Int = 1,
        @Query("datetime") datetime: String? = null,
        // Sans filtre, l'API renvoie tous les arrêts de chaque course (~4 Mo pour 400 départs).
        @Query("fields[]") fields: List<String> = BOARD_FIELDS,
    ): StationboardResponse

    @GET("trip")
    suspend fun trip(
        @Query("id") id: String,
        @Query("date") date: String? = null,
    ): TripsResponse

    @GET("connections")
    suspend fun connections(
        @Query("from") from: String,
        @Query("to") to: String,
        @Query("limit") limit: Int = 4,
        @Query("date") date: String? = null,
        @Query("time") time: String? = null,
        @Query("isArrivalTime") isArrivalTime: Int = 0,
    ): ConnectionsResponse

    companion object {
        val BOARD_FIELDS = listOf(
            "station",
            "stationboard/stop",
            "stationboard/name",
            "stationboard/category",
            "stationboard/categoryCode",
            "stationboard/number",
            "stationboard/to",
            "stationboard/trip",
            "stationboard/cancelled",
        )

        private const val BASE_URL = "https://transport.opendata.ch/v1/"

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
            isLenient = true
        }

        fun create(): TransportApi {
            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder().header("User-Agent", "UltraTPG-Android/0.2").build()
                    // Sur téléphone, une requête échoue souvent pendant un passage wifi ↔ 4G ou au réveil
                    // du réseau : on réessaie deux fois (0,5 s puis 1,5 s) avant d'abandonner.
                    var attempt = 0
                    while (true) {
                        try {
                            return@addInterceptor chain.proceed(req)
                        } catch (e: java.io.IOException) {
                            if (attempt >= 2 || chain.call().isCanceled()) throw e
                            Thread.sleep(if (attempt == 0) 500L else 1_500L)
                            attempt++
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") error("unreachable")
                }
                .build()
            return Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(TransportApi::class.java)
        }
    }
}
