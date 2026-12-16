package com.heyiq.agent

import com.heyiq.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

@Serializable
data class PlannerRequest(
    val prompt: String,
    val uiTreeJson: String,
    val activePackage: String = ""
)

@Serializable
data class PlannerResponse(
    val summary: String,
    val actions: List<AgentAction> = emptyList()
)

interface PlannerApiService {
    // TODO: Point this endpoint at your preferred tool-calling LLM gateway before production demo
    @POST("v1/plan")
    suspend fun plan(
        @Header("Authorization") bearerToken: String,
        @Body request: PlannerRequest
    ): PlannerResponse
}

/**
 * OkHttp + Retrofit + Kotlinx Serialization tool-calling LLM planner client.
 * Safely compiles and runs with an empty BuildConfig.LLM_API_KEY by falling back
 * to a deterministic offline stub plan during local development.
 */
class CloudPlannerClient(
    baseUrl: String = "https://api.example.heyiq.local/"
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
        )
        .build()

    private val apiService: PlannerApiService = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(PlannerApiService::class.java)

    suspend fun planActions(
        userPrompt: String,
        uiTreeJson: String,
        activePackage: String = ""
    ): PlannerResponse {
        val apiKey = BuildConfig.LLM_API_KEY
        if (apiKey.isBlank()) {
            // Offline hackathon stub: enables full pipeline testing before adding LLM_API_KEY
            return buildStubPlan(userPrompt)
        }

        return runCatching {
            apiService.plan(
                bearerToken = "Bearer $apiKey",
                request = PlannerRequest(
                    prompt = userPrompt,
                    uiTreeJson = uiTreeJson,
                    activePackage = activePackage
                )
            )
        }.getOrElse {
            // TODO: Add retry with exponential backoff and surface network diagnostics
            PlannerResponse(
                summary = "Assistant service is currently offline",
                actions = listOf(AgentAction.Done("Completed offline fallback for: $userPrompt"))
            )
        }
    }

    private fun buildStubPlan(prompt: String): PlannerResponse {
        val lower = prompt.lowercase()
        val actions = mutableListOf<AgentAction>()

        if (lower.contains("dnd") || lower.contains("do not disturb")) {
            actions += AgentAction.SystemToggle(target = "dnd", enabled = true)
        }
        if (lower.contains("scroll")) {
            actions += AgentAction.Scroll(forward = !lower.contains("up"))
        }
        if (lower.contains("reply") || lower.contains("whatsapp") || lower.contains("message")) {
            actions += AgentAction.TapNode(text = "Reply")
            actions += AgentAction.TypeText(hintOrText = "Message", value = "Joining in 10 mins")
            actions += AgentAction.TapNode(text = "Send")
            actions += AgentAction.Reply("Replied inline without leaving your app")
        }

        val summary = when {
            lower.contains("reply") || lower.contains("whatsapp") || lower.contains("message") ->
                "Replied to your message"
            lower.contains("scroll") ->
                "Scrolled screen"
            else -> {
                actions += AgentAction.Done("Completed offline fallback")
                "I'm offline right now. Try asking for alarms, timers, volume, apps, or phone health."
            }
        }

        return PlannerResponse(
            summary = summary,
            actions = actions
        )
    }
}
