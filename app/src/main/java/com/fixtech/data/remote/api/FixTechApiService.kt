package com.fixtech.data.remote.api

import com.fixtech.data.remote.dto.ApiMessageResponseDto
import com.fixtech.data.remote.dto.AuthResponseDto
import com.fixtech.data.remote.dto.CertificateDto
import com.fixtech.data.remote.dto.DeviceDto
import com.fixtech.data.remote.dto.FileUploadRequestDto
import com.fixtech.data.remote.dto.FileUploadResponseDto
import com.fixtech.data.remote.dto.ForgotPasswordRequestDto
import com.fixtech.data.remote.dto.GuideDto
import com.fixtech.data.remote.dto.ImageUploadRequestDto
import com.fixtech.data.remote.dto.ImageUploadResponseDto
import com.fixtech.data.remote.dto.LoginRequestDto
import com.fixtech.data.remote.dto.RegisterRequestDto
import com.fixtech.data.remote.dto.ResetPasswordRequestDto
import com.fixtech.data.remote.dto.SendCodeRequestDto
import com.fixtech.data.remote.dto.UserDto
import com.fixtech.data.remote.dto.VerifyCodeRequestDto
import com.fixtech.data.remote.dto.VerifyPasswordRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

interface FixTechApiService {

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequestDto): AuthResponseDto

    @POST("api/auth/request-code")
    suspend fun requestVerificationCode(@Body request: SendCodeRequestDto): ApiMessageResponseDto

    @POST("api/auth/verify-code")
    suspend fun verifyVerificationCode(@Body request: VerifyCodeRequestDto): ApiMessageResponseDto

    @POST("api/auth/verify-password")
    suspend fun verifyPassword(@Body request: VerifyPasswordRequestDto): ApiMessageResponseDto

    @POST("api/auth/register")
    suspend fun register(@Body request: RegisterRequestDto): AuthResponseDto

    @POST("api/auth/forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequestDto): ApiMessageResponseDto

    @POST("api/auth/reset-password")
    suspend fun resetPassword(@Body request: ResetPasswordRequestDto): ApiMessageResponseDto

    @GET("api/users/{id}")
    suspend fun getUserById(@Path("id") id: String): UserDto

    @PUT("api/users/{id}")
    suspend fun updateUser(
        @Path("id") id: String,
        @Body user: UserDto
    ): UserDto

    @DELETE("api/users/{id}")
    suspend fun deleteUser(@Path("id") id: String): Response<Unit>

    @GET("api/users/{id}/certificates")
    suspend fun getUserCertificates(@Path("id") technicianId: String): List<CertificateDto>

    @POST("api/users/{id}/certificates")
    suspend fun addUserCertificate(
        @Path("id") technicianId: String,
        @Body certificate: CertificateDto
    ): CertificateDto

    @DELETE("api/users/{id}/certificates/{certId}")
    suspend fun deleteUserCertificate(
        @Path("id") technicianId: String,
        @Path("certId") certificateId: String
    ): Response<Unit>

    @POST("api/files")
    suspend fun uploadFile(@Body request: FileUploadRequestDto): FileUploadResponseDto

    @POST("api/images")
    suspend fun uploadImage(@Body request: ImageUploadRequestDto): ImageUploadResponseDto

    @GET("api/devices")
    suspend fun getDevices(): List<DeviceDto>

    @POST("api/devices")
    suspend fun createDevice(@Body device: DeviceDto): DeviceDto

    @PUT("api/devices/{id}")
    suspend fun updateDevice(@Path("id") id: String, @Body device: DeviceDto): DeviceDto

    @DELETE("api/devices/{id}")
    suspend fun deleteDevice(@Path("id") id: String): Response<Unit>

    @GET("api/guides")
    suspend fun getGuides(): List<GuideDto>

    @POST("api/guides")
    suspend fun createGuide(@Body guide: GuideDto): GuideDto

    @PUT("api/guides/{id}")
    suspend fun updateGuide(@Path("id") id: String, @Body guide: GuideDto): GuideDto

    @DELETE("api/guides/{id}")
    suspend fun deleteGuide(@Path("id") id: String): Response<Unit>
}
