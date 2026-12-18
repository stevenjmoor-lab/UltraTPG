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
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("User-Agent", "UltraTPG-Android/0.1")
                            .build()
                    )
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
