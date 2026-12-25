package ir.jibit.notifier.provider.sms.farazsms

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import ir.jibit.notifier.config.http.HttpProperties
import ir.jibit.notifier.provider.FailedNotification
import ir.jibit.notifier.provider.Notification
import ir.jibit.notifier.provider.NotificationResponse
import ir.jibit.notifier.provider.Notifier
import ir.jibit.notifier.provider.SuccessfulNotification
import ir.jibit.notifier.provider.sms.SmsNotification
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import java.net.URI
import java.net.URI.create
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture
import java.util.concurrent.ExecutorService
import java.util.function.BiFunction

/**
 * A Faraz SMS implementation of [Notifier] responsible for sending text messages.
 *
 * @param properties Encapsulates the Faraz SMS related properties.
 * @param httpProperties Encapsulates the HTTP configurations.
 * @param httpClient The HTTP client used to send requests to Faraz SMS.
 * @param ioExecutor Responsible for running all IO-bound tasks.
 */
@Service
@EnableConfigurationProperties(FarazSmsProperties::class)
@ConditionalOnProperty(name = ["sms-providers.use"], havingValue = "farazsms")
class FarazSmsNotifier(private val properties: FarazSmsProperties,
                       private val httpProperties: HttpProperties,
                       private val httpClient: HttpClient,
                       private val ioExecutor: ExecutorService) : Notifier {

    /**
     * Used to serialize the JSON request body expected by the Faraz SMS API.
     */
    private val objectMapper = jacksonObjectMapper()

    /**
     * Can only handle SMS notifications.
     */
    override fun canNotify(notification: Notification) = notification is SmsNotification

    /**
     * Builds the HTTP request and sends it to Faraz SMS.
     */
    override fun notify(notification: Notification): CompletableFuture<NotificationResponse> {
        try {
            return when (notification) {
                is SmsNotification -> sendSms(notification)
                else -> return completedFuture(FailedNotification(log = "The ${notification::class.simpleName} is not supported"))
            }
        } catch (e: Exception) {
            return completedFuture(FailedNotification(e))
        }
    }

    /**
     * Responsible to call the send sms API.
     */
    private fun sendSms(notification: Notification): CompletableFuture<NotificationResponse> {
        val sms = notification as SmsNotification
        val uri = properties.simpleSmsUri()
        val body = objectMapper.writeValueAsString(
            mapOf(
                "text" to sms.message,
                "recipients" to sms.recipients.toList(),
                "line_number" to properties.sender,
                "number_format" to "english"
            )
        )
        val request = HttpRequest.newBuilder(uri)
            .timeout(httpProperties.timeout)
            .header("Api-Key", properties.apiKey!!)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(BodyPublishers.ofString(body))
            .build()

        return httpClient.sendAsync(request, BodyHandlers.ofString()).handleIo { response, exception ->
            if (exception != null) FailedNotification(exception = exception)
            else handleResponse(response)
        }
    }

    /**
     * If the status code from the Faraz SMS API is anything less than 300, then we would consider this as a successful
     * API call. Otherwise, it would be considered as a failed attempt.
     */
    private fun handleResponse(response: HttpResponse<String>): NotificationResponse {
        if (response.statusCode() < 300) {
            return SuccessfulNotification(response.body())
        }

        return FailedNotification(log = response.body())
    }

    /**
     * Constructs the appropriate URL for sending a SMS based on the [FarazSmsProperties].
     */
    private fun FarazSmsProperties.simpleSmsUri(): URI {
        val normalized = baseUrl!!.trimEnd('/')
        return create("$normalized/ws/v1/sms/simple")
    }

    private fun <T, U> CompletableFuture<T>.handleIo(fn: (T, Throwable?) -> U): CompletableFuture<U> =
        handleAsync(BiFunction { ok, failure -> fn(ok, failure) }, ioExecutor)
}
