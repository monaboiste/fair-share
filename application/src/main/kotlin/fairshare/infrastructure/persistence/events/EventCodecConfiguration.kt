package fairshare.infrastructure.persistence.events

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
internal class EventCodecConfiguration {
    @Bean
    fun eventCodec(codecs: List<EventTypeCodec<*>>): EventCodec = DelegatingEventCodec(codecs)
}
