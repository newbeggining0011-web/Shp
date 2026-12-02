package com.example.data.integration

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class CreateSpreadsheetRequest(
    val properties: SpreadsheetProperties,
    val sheets: List<SheetDefinition>
)

@JsonClass(generateAdapter = true)
data class SpreadsheetProperties(
    val title: String
)

@JsonClass(generateAdapter = true)
data class SheetDefinition(
    val properties: SheetProperties
)

@JsonClass(generateAdapter = true)
data class SheetProperties(
    val title: String = "Ledger"
)

@JsonClass(generateAdapter = true)
data class SpreadsheetResponse(
    val spreadsheetId: String,
    val spreadsheetUrl: String
)

@JsonClass(generateAdapter = true)
data class ValueRangeBody(
    val range: String? = null,
    val majorDimension: String = "ROWS",
    val values: List<List<String>> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UpdateValuesResponse(
    val spreadsheetId: String? = null,
    val updatedRows: Int? = null,
    val updatedCells: Int? = null
)

@JsonClass(generateAdapter = true)
data class ClearValuesRequest(
    val placeholder: String? = null
)

@JsonClass(generateAdapter = true)
data class DrivePermissionRequest(
    val role: String = "reader",
    val type: String = "user",
    val emailAddress: String
)

@JsonClass(generateAdapter = true)
data class DrivePermissionItem(
    val id: String,
    val type: String? = null,
    val role: String? = null,
    val emailAddress: String? = null
)

@JsonClass(generateAdapter = true)
data class DrivePermissionsListResponse(
    val permissions: List<DrivePermissionItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class GoogleUserInfoResponse(
    val email: String? = null,
    val name: String? = null
)

interface GoogleSheetsApi {
    @POST("v4/spreadsheets")
    suspend fun createSpreadsheet(
        @Header("Authorization") bearerToken: String,
        @Body body: CreateSpreadsheetRequest
    ): Response<SpreadsheetResponse>

    @GET("v4/spreadsheets/{spreadsheetId}/values/{range}")
    suspend fun getValues(
        @Header("Authorization") bearerToken: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range") range: String
    ): Response<ValueRangeBody>

    @POST("v4/spreadsheets/{spreadsheetId}/values/{range}:clear")
    suspend fun clearValues(
        @Header("Authorization") bearerToken: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range") range: String,
        @Body body: ClearValuesRequest = ClearValuesRequest()
    ): Response<Unit>

    @PUT("v4/spreadsheets/{spreadsheetId}/values/{range}")
    suspend fun updateValues(
        @Header("Authorization") bearerToken: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range") range: String,
        @Query("valueInputOption") valueInputOption: String = "RAW",
        @Body body: ValueRangeBody
    ): Response<UpdateValuesResponse>
}

interface GoogleDriveApi {
    @POST("drive/v3/files/{fileId}/permissions")
    suspend fun createPermission(
        @Header("Authorization") bearerToken: String,
        @Path("fileId") fileId: String,
        @Query("sendNotificationEmail") sendNotificationEmail: Boolean = true,
        @Body body: DrivePermissionRequest
    ): Response<DrivePermissionItem>

    @GET("drive/v3/files/{fileId}/permissions")
    suspend fun listPermissions(
        @Header("Authorization") bearerToken: String,
        @Path("fileId") fileId: String,
        @Query("fields") fields: String = "permissions(id,type,role,emailAddress)"
    ): Response<DrivePermissionsListResponse>

    @DELETE("drive/v3/files/{fileId}/permissions/{permissionId}")
    suspend fun deletePermission(
        @Header("Authorization") bearerToken: String,
        @Path("fileId") fileId: String,
        @Path("permissionId") permissionId: String
    ): Response<Unit>

    @GET("oauth2/v3/userinfo")
    suspend fun getUserInfo(
        @Header("Authorization") bearerToken: String
    ): Response<GoogleUserInfoResponse>
}

object GoogleApiClientFactory {
    private val okHttpClient: OkHttpClient by lazy {
        // Never log Authorization headers or sensitive financial payloads
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.NONE
        }
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    fun createSheetsApi(): GoogleSheetsApi =
        Retrofit.Builder()
            .baseUrl("https://sheets.googleapis.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(GoogleSheetsApi::class.java)

    fun createDriveApi(): GoogleDriveApi =
        Retrofit.Builder()
            .baseUrl("https://www.googleapis.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(GoogleDriveApi::class.java)
}

class NetworkConnectivityObserver(private val context: Context) {
    fun isCurrentlyOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun observeOnline(): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isCurrentlyOnline())
            }

            override fun onLost(network: Network) {
                trySend(isCurrentlyOnline())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                )
            }
        }
        trySend(isCurrentlyOnline())
        cm.registerDefaultNetworkCallback(callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()
}
