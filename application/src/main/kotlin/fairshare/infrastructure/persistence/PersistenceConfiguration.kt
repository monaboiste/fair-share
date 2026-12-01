package fairshare.infrastructure.persistence

import fairshare.infrastructure.persistence.events.EventCodecConfiguration
import fairshare.infrastructure.persistence.groups.protobuf.GroupEventCodecConfiguration
import fairshare.infrastructure.persistence.sqlite.config.SqliteConfiguration
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

/** Assembles the durable event codecs and SQLite persistence adapters. */
@Configuration(proxyBeanMethods = false)
@Import(EventCodecConfiguration::class, GroupEventCodecConfiguration::class, SqliteConfiguration::class)
internal class PersistenceConfiguration
