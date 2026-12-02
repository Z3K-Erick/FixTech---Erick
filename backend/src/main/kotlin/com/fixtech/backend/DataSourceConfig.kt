package com.fixtech.backend

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.sql.DataSource
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class DataSourceConfig {

    @Bean
    fun dataSource(): DataSource {
        val rawDatabaseUrl = System.getenv("DATABASE_URL")?.trim().orEmpty()
        val config = HikariConfig()

        if (rawDatabaseUrl.isNotBlank()) {
            val normalizedForUri = when {
                rawDatabaseUrl.startsWith("jdbc:postgresql://", ignoreCase = true) ->
                    "postgresql://" + rawDatabaseUrl.substring("jdbc:postgresql://".length)
                rawDatabaseUrl.startsWith("postgres://", ignoreCase = true) ->
                    "postgresql://" + rawDatabaseUrl.substring("postgres://".length)
                else -> rawDatabaseUrl
            }

            val uri = URI(normalizedForUri)
            val host = uri.host ?: error("DATABASE_URL inválida: falta el host")
            val port = if (uri.port > 0) uri.port else 5432
            val dbPath = uri.path?.takeIf { it.isNotBlank() } ?: "/"
            val querySuffix = uri.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" } ?: ""

            config.driverClassName = "org.postgresql.Driver"
            config.jdbcUrl = "jdbc:postgresql://$host:$port$dbPath$querySuffix"

            val userInfo = uri.rawUserInfo
            if (!userInfo.isNullOrBlank()) {
                val colonIndex = userInfo.indexOf(':')
                if (colonIndex >= 0) {
                    config.username = URLDecoder.decode(
                        userInfo.substring(0, colonIndex),
                        StandardCharsets.UTF_8
                    )
                    config.password = URLDecoder.decode(
                        userInfo.substring(colonIndex + 1),
                        StandardCharsets.UTF_8
                    )
                } else {
                    config.username = URLDecoder.decode(userInfo, StandardCharsets.UTF_8)
                    config.password = System.getenv("DATABASE_PASSWORD")?.trim().orEmpty()
                }
            } else {
                System.getenv("DATABASE_USERNAME")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    config.username = it
                }
                System.getenv("DATABASE_PASSWORD")?.trim()?.let {
                    config.password = it
                }
            }

            config.maximumPoolSize = 5
            config.minimumIdle = 1
        } else {
            // Respaldo local con H2 cuando DATABASE_URL no está definida
            config.driverClassName = "org.h2.Driver"
            config.jdbcUrl = "jdbc:h2:mem:fixtechdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
            config.username = "sa"
            config.password = ""
        }

        return HikariDataSource(config)
    }
}
