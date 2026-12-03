package lovehan1me.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import lovehan1me.data.NetworkRepo
import lovehan1me.site.AutoMirrorSwitch
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NetworkRequestReplayTest {
    @Test
    fun writeResponseLostDoesNotSwitchMirrorsOrResend() = runBlocking {
        val lost = IOException("write accepted, response lost")
        var delivered = 0
        var switches = 0
        HttpClient(MockEngine) {
            engine {
                addHandler {
                    delivered++
                    throw lost
                }
            }
        }.use { client ->
            val failure = assertFailsWith<IOException> {
                NetworkRepo.ioRequest(
                    request = { client.post("https://hanime1.me/createComment") },
                    switchMirror = {
                        switches++
                        AutoMirrorSwitch.Result.Switched("hanime1.me", "hanime1.com")
                    },
                )
            }
            assertEquals(lost.message, failure.message)
            assertEquals(1, delivered)
            assertEquals(0, switches)
        }
    }

    @Test
    fun readCanRetryOnNewMirror() = runBlocking {
        var host = "hanime1.me"
        val requests = mutableListOf<String>()
        HttpClient(MockEngine) {
            engine {
                addHandler { request ->
                    requests += request.url.host
                    if (request.url.host == "hanime1.me") throw IOException("response lost")
                    respond("mirror")
                }
            }
        }.use { client ->
            val response = NetworkRepo.ioRequest(
                request = { client.get("https://$host/") },
                allowReplay = true,
                switchMirror = {
                    host = "hanime1.com"
                    AutoMirrorSwitch.Result.Switched("hanime1.me", host)
                },
            )
            assertEquals("mirror", response.bodyAsText())
            assertEquals(listOf("hanime1.me", "hanime1.com"), requests)
        }
    }
}
