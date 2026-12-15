package go

import android.content.Context

/**
 * Compile-only fallback stub used ONLY in local/sandbox environments when
 * `app/libs/wagateway.aar` has not been generated yet. Excluded automatically
 * whenever `app/libs/wagateway.aar` is present (including all GitHub Actions builds).
 */
object Seq {
    @JvmStatic
    fun setContext(context: Context) {
        // No-op stub for gomobile runtime context binding
    }
}
