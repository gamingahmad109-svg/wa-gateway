package wagateway

/**
 * Compile-only fallback stub used ONLY when `app/libs/wagateway.aar` is absent.
 * Excluded automatically whenever `app/libs/wagateway.aar` is present.
 */
object Wagateway {
    @JvmStatic
    fun newClient(dbPath: String, listener: WaEventListener?): Client {
        return Client(dbPath, listener)
    }
}
