package fairshare.infrastructure.persistence.groups.protobuf

import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.infrastructure.persistence.events.EventTypeCodec
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
internal class GroupEventCodecConfiguration {
    @Bean
    fun groupEstablishedCodec(): EventTypeCodec<GroupEstablished> = ProtoGroupEstablishedCodec

    @Bean
    fun settlementCurrencyChangedCodec(): EventTypeCodec<SettlementCurrencyChanged> =
        ProtoSettlementCurrencyChangedCodec
}
