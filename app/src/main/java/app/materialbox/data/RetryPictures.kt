package app.materialbox.data

import okhttp3.Interceptor
import okhttp3.Response

/** Picture servers also turn requests away when a whole page of posters is asked for at once: tries those again. */
class RetryPictures(private val waits: List<Long> = listOf(1_000, 3_000), private val sleep: (Long) -> Unit = Thread::sleep) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var answer = chain.proceed(chain.request())
        for (wait in waits) {
            if (answer.code != 429 && answer.code !in 502..504 || chain.call().isCanceled()) break
            answer.close()
            sleep(wait)
            answer = chain.proceed(chain.request())
        }
        return answer
    }
}
