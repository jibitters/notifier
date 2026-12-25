package ir.jibit.notifier.provider.sms.farazsms

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.ConstructorBinding
import org.springframework.validation.annotation.Validated
import javax.validation.constraints.NotBlank

/**
 * Encapsulates Faraz SMS related configuration properties.
 */
@Validated
@ConstructorBinding
@ConfigurationProperties(prefix = "sms-providers.farazsms")
class FarazSmsProperties(

    /**
     * Represents Faraz SMS API key to authorize us for using the Faraz SMS API.
     */
    @field:NotBlank(message = "The Faraz SMS API key is required (sms-providers.farazsms.api-key)")
    val apiKey: String? = null,

    /**
     * The Faraz SMS base URL which by default is https://api.farazsms.com.
     */
    @field:NotBlank(message = "The Faraz SMS Base URL is required (sms-providers.farazsms.base-url)")
    val baseUrl: String? = "https://api.farazsms.com",

    /**
     * With that number we send SMS to user.
     */
    @field:NotBlank(message = "The Faraz SMS sender is required (sms-providers.farazsms.sender)")
    val sender: String? = null
)
