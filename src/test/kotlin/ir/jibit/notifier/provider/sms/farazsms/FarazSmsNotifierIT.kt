package ir.jibit.notifier.provider.sms.farazsms

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.ok
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.status
import com.github.tomakehurst.wiremock.client.WireMock.stubFor
import com.github.tomakehurst.wiremock.http.Fault.MALFORMED_RESPONSE_CHUNK
import ir.jibit.notifier.WireMockExtension
import ir.jibit.notifier.config.dispatcher.IoDispatcher
import ir.jibit.notifier.config.http.HttpConfiguration
import ir.jibit.notifier.provider.FailedNotification
import ir.jibit.notifier.provider.Notification
import ir.jibit.notifier.provider.SuccessfulNotification
import ir.jibit.notifier.provider.sms.CallNotification
import ir.jibit.notifier.provider.sms.SmsNotification
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.ConfigFileApplicationContextInitializer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.ComponentScan
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.junit.jupiter.SpringExtension
import java.io.IOException
import java.net.http.HttpTimeoutException
import java.util.stream.Stream

/**
 * Integration tests for Faraz SMS notifier.
 */
@ActiveProfiles("test")
@ExtendWith(SpringExtension::class, WireMockExtension::class)
@TestPropertySource(properties = ["sms-providers.use=farazsms"])
@ContextConfiguration(initializers = [ConfigFileApplicationContextInitializer::class])
internal class FarazSmsNotifierIT {

    /**
     * Subject under test.
     */
    @Autowired
    private lateinit var notifier: FarazSmsNotifier

    @ParameterizedTest
    @MethodSource("provideNotifications")
    fun `Only Supports SMS Notifications`(notification: Notification, expected: Boolean) {
        assertThat(notifier.canNotify(notification)).isEqualTo(expected)
    }

    @Test
    fun `Invalid Notification -- Should Return FailedNotification`() {
        val response = notifier.notify(UnsupportedNotification).join()
        assertThat(response).isInstanceOf(FailedNotification::class.java)
        response as FailedNotification
        assertThat(response.exception).isNull()
        assertThat(response.log).isEqualTo("The UnsupportedNotification is not supported")
    }

    @Test
    fun `CALL Notification -- Should Return FailedNotification`() {
        val response = notifier.notify(CallNotification("message", setOf("09129129123"))).join()
        assertThat(response).isInstanceOf(FailedNotification::class.java)
        response as FailedNotification
        assertThat(response.exception).isNull()
        assertThat(response.log).isEqualTo("The CallNotification is not supported")
    }

    @Test
    fun `SMS Notification -- 2xx Response -- Should Return SuccessfulNotification`() {
        val apiResponse = successfulResponse()
        stubSimpleSms(ok(apiResponse))

        val sms = SmsNotification("message", setOf("09129129123"))
        val response = notifier.notify(sms).join()

        assertThat(response).isInstanceOf(SuccessfulNotification::class.java)
        response as SuccessfulNotification
        assertThat(response.log).isEqualTo(apiResponse)
    }

    @Test
    fun `SMS Notification -- 4xx or 5xx Response -- Should Return FailedNotification`() {
        val apiResponse = fourXXXResponse()
        stubSimpleSms(status(412).withBody(apiResponse))

        val sms = SmsNotification("message", setOf("09129129123"))
        val response = notifier.notify(sms).join()

        assertThat(response).isInstanceOf(FailedNotification::class.java)
        response as FailedNotification
        assertThat(response.log).isEqualTo(apiResponse)
        assertThat(response.exception).isNull()
    }

    @Test
    fun `SMS Notification -- Unexpected Response -- Should Return FailedNotification`() {
        stubSimpleSms(aResponse().withFault(MALFORMED_RESPONSE_CHUNK))

        val sms = SmsNotification("message", setOf("09129129123"))
        val response = notifier.notify(sms).join()

        assertThat(response).isInstanceOf(FailedNotification::class.java)
        response as FailedNotification
        assertThat(response.log).isNull()
        assertThat(response.exception).hasCauseInstanceOf(IOException::class.java)
    }

    @Test
    fun `SMS Notification -- Unexpected Delay -- Should Return FailedNotification`() {
        stubSimpleSms(aResponse().withFixedDelay(2000).withBody(""))

        val sms = SmsNotification("message", setOf("09129129123"))
        val response = notifier.notify(sms).join()

        assertThat(response).isInstanceOf(FailedNotification::class.java)
        response as FailedNotification
        assertThat(response.log).isNull()
        assertThat(response.exception).hasCauseInstanceOf(HttpTimeoutException::class.java)
    }

    private fun stubSimpleSms(response: ResponseDefinitionBuilder) {
        stubFor(
            post("/ws/v1/sms/simple")
                .withHeader("Api-Key", equalTo("token"))
                .withHeader("Content-Type", containing("application/json"))
                .withHeader("Accept", equalTo("application/json"))
                .withRequestBody(
                    equalToJson(
                        """
                        {
                          "text": "message",
                          "recipients": ["09129129123"],
                          "line_number": "sender",
                          "number_format": "english"
                        }
                        """.trimIndent()
                    )
                )
                .willReturn(response)
        )
    }

    private fun successfulResponse() = """
        {
            "status": "success",
            "message": "",
            "data": {
                "id": 8792343,
                "type": "simple",
                "status": "in-queue"
            }
        }
        """.trimIndent()

    private fun fourXXXResponse() = """
        {
            "status": "error",
            "message": "ارسال کننده نامعتبر است"
        }
        """.trimIndent()

    companion object {

        @JvmStatic
        @Suppress("unused")
        fun provideNotifications(): Stream<Arguments> = Stream.of(
            arguments(SmsNotification("", setOf()), true),
            arguments(CallNotification("", setOf()), false),
            arguments(UnsupportedNotification, false)
        )
    }

    /**
     * A simple test configuration to pickup the required notifiers.
     */
    @TestConfiguration
    @Suppress("ProtectedInFinal")
    @ComponentScan(basePackageClasses = [FarazSmsNotifier::class, HttpConfiguration::class, IoDispatcher::class])
    protected class FarazSmsNotifierITConfig

    /**
     * An invalid implementation of a notification.
     */
    private object UnsupportedNotification : Notification
}
