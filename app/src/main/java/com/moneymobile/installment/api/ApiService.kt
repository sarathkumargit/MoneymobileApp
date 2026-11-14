package com.moneymobile.installment.api

import com.moneymobile.installment.model.*
import retrofit2.Response
import retrofit2.http.*

interface ApiService {

    /** Called once during USB enrollment */
    @POST("devices/enroll")
    suspend fun enrollDevice(
        @Body request: EnrollmentRequest
    ): Response<EnrollmentResponse>

    /** Token-free setup: register this phone to a shop by its IMEI + the shop secret */
    @POST("devices/auto-enroll")
    suspend fun autoEnroll(
        @Body request: AutoEnrollRequest
    ): Response<EnrollmentResponse>

    /** Periodic status ping from the device (every 4 hours) */
    @POST("devices/heartbeat")
    suspend fun sendHeartbeat(
        @Body request: HeartbeatRequest
    ): Response<HeartbeatResponse>

    /** Report security events (SIM change, admin disabled, tamper) */
    @POST("devices/security-event")
    suspend fun reportSecurityEvent(
        @Body request: SecurityEventRequest
    ): Response<ApiResponse<Unit>>

    /** Customer taps "Request unlock" — send device + customer details to the shop */
    @POST("devices/unlock-request")
    suspend fun requestUnlock(
        @Body request: UnlockRequestBody
    ): Response<ApiResponse<Unit>>

    /** Online app update: how far the download / install got */
    @POST("devices/app-update")
    suspend fun reportAppUpdate(
        @Body request: AppUpdateStatusRequest
    ): Response<ApiResponse<Unit>>

    /** How setting up this phone went (steps + any crash) — shown to the shop on Device Mgmt */
    @POST("devices/setup-report")
    suspend fun reportSetup(
        @Body request: SetupReportRequest
    ): Response<ApiResponse<Unit>>

    /** App 1.11.0+: register the hardware device key (Android key attestation) */
    @POST("devices/attest")
    suspend fun attest(
        @Body request: AttestRequest
    ): Response<AttestResponse>

    /** Acknowledge a command received from backend */
    @POST("devices/command-ack")
    suspend fun acknowledgeCommand(
        @Body request: CommandAckRequest
    ): Response<ApiResponse<Unit>>
}
