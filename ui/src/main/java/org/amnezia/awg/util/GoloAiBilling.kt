package org.amnezia.awg.util

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Клиент пользовательского API GOLOAi: тарифные пакеты, функции по тарифу,
 * платёжные шлюзы и ручные заявки на оплату.
 */
object GoloAiBilling {
    data class FeaturePackage(
        val id: Int,
        val name: String,
        val description: String,
        val priceCents: Int,
        val priceDisplay: String,
        val periodDays: Int,
        val permissions: List<String>,
        val reusable: Boolean,
        val vpnTrafficLimitMb: Int,
        val vpnMaxKeys: Int,
        val vpnOverageRubPerGb: Int
    )

    data class FeatureGrant(
        val id: Int,
        val packageId: Int?,
        val packageName: String,
        val permission: String,
        val startsAt: String,
        val expiresAt: String?,
        val status: String
    )

    data class Entitlements(
        val allowed: Boolean,
        val status: String,
        val statusLabel: String,
        val source: String,
        val capabilities: Map<String, Boolean>
    )

    data class PaymentMethod(
        val id: Int,
        val name: String,
        val currency: String,
        val network: String,
        val walletAddress: String
    )

    data class PaymentRequest(
        val id: Int,
        val methodName: String,
        val amount: String,
        val currency: String,
        val txid: String,
        val status: String,
        val periodDays: Int,
        val packageName: String?,
        val gateway: String,
        val rejectReason: String?,
        val createdAt: String
    )

    data class SubscriptionPlan(
        val status: String,
        val statusLabel: String,
        val daysRemaining: Int?,
        val periodEnd: String?,
        val instructions: String,
        val paymentMethods: List<PaymentMethod>,
        val pendingRequest: PaymentRequest?,
        val recentRequests: List<PaymentRequest>
    )

    data class CheckoutInfo(
        val paymentMethods: List<PaymentMethod>,
        val yoomoneyEnabled: Boolean,
        val yoomoneyCurrency: String,
        val duckgoEnabled: Boolean,
        val duckgoCurrency: String,
        val cryptoEnabled: Boolean,
        val cryptoAsset: String,
        val cryptoNetwork: String,
        val usdRubRate: Int
    )

    data class YoomoneyCheckout(
        val requestId: Int,
        val redirectUrl: String,
        val amount: String,
        val currency: String,
        val label: String,
        val periodDays: Int
    )

    data class DuckGoCheckout(
        val requestId: Int,
        val redirectUrl: String,
        val amount: String,
        val currency: String,
        val label: String,
        val periodDays: Int
    )

    data class CryptoCheckout(
        val requestId: Int,
        val ref: String,
        val address: String,
        val asset: String,
        val network: String,
        val amount: String,
        val note: String,
        val qrValue: String
    )

    class HttpStatusException(val code: Int, message: String) : Exception(message)

    fun getPackages(context: Context): List<FeaturePackage> {
        val data = requestJson(context, "GET", "/api/feature-packages", auth = false).optJSONArray("data")
        return data?.let { arr ->
            (0 until arr.length()).map { parsePackage(arr.optJSONObject(it) ?: JSONObject()) }
        } ?: emptyList()
    }

    fun getMyPackages(context: Context): List<FeatureGrant> {
        val data = requestJson(context, "GET", "/api/subscription/my-packages").optJSONArray("data")
        return data?.let { arr ->
            (0 until arr.length()).map { parseGrant(arr.optJSONObject(it) ?: JSONObject()) }
        } ?: emptyList()
    }

    fun getUsedPackageIds(context: Context): Set<Int> {
        val data = requestJson(context, "GET", "/api/feature-packages/my-used").optJSONArray("data")
        val result = mutableSetOf<Int>()
        if (data != null) for (i in 0 until data.length()) result.add(data.optInt(i))
        return result
    }

    fun getEntitlements(context: Context): Entitlements {
        val d = requestJson(context, "GET", "/api/subscription/entitlements").optJSONObject("data") ?: JSONObject()
        val caps = mutableMapOf<String, Boolean>()
        d.optJSONObject("capabilities")?.let { obj ->
            for (key in obj.keys()) caps[key] = obj.optBoolean(key, false)
        }
        return Entitlements(
            allowed = d.optBoolean("allowed", false),
            status = d.str("status"),
            statusLabel = d.str("statusLabel"),
            source = d.str("source"),
            capabilities = caps
        )
    }

    fun getPlan(context: Context): SubscriptionPlan? {
        val root = try {
            requestJson(context, "GET", "/api/subscription/plan")
        } catch (e: HttpStatusException) {
            if (e.code == 404) return null
            throw e
        }
        val d = root.optJSONObject("data") ?: return null
        val methods = mutableListOf<PaymentMethod>()
        d.optJSONArray("paymentMethods")?.let { arr ->
            for (i in 0 until arr.length()) {
                methods.add(parsePaymentMethod(arr.optJSONObject(i) ?: JSONObject()))
            }
        }
        val recent = mutableListOf<PaymentRequest>()
        d.optJSONArray("recentRequests")?.let { arr ->
            for (i in 0 until arr.length()) {
                recent.add(parsePaymentRequest(arr.optJSONObject(i) ?: JSONObject()))
            }
        }
        return SubscriptionPlan(
            status = d.str("status"),
            statusLabel = d.str("statusLabel"),
            daysRemaining = d.intOrNull("daysRemaining"),
            periodEnd = d.strOrNull("periodEnd"),
            instructions = d.str("instructions"),
            paymentMethods = methods,
            pendingRequest = d.optJSONObject("pendingRequest")?.let { parsePaymentRequest(it) },
            recentRequests = recent
        )
    }

    fun getCheckoutInfo(context: Context): CheckoutInfo {
        val d = requestJson(context, "GET", "/api/feature-packages/checkout-info").optJSONObject("data")
            ?: JSONObject()
        val methods = mutableListOf<PaymentMethod>()
        d.optJSONArray("paymentMethods")?.let { arr ->
            for (i in 0 until arr.length()) {
                methods.add(parsePaymentMethod(arr.optJSONObject(i) ?: JSONObject()))
            }
        }
        val gateways = d.optJSONObject("gateways") ?: JSONObject()
        val yoomoney = gateways.optJSONObject("yoomoney") ?: JSONObject()
        val duckgo = gateways.optJSONObject("duckgo") ?: JSONObject()
        val crypto = gateways.optJSONObject("crypto") ?: JSONObject()
        return CheckoutInfo(
            paymentMethods = methods,
            yoomoneyEnabled = yoomoney.optBoolean("enabled", false),
            yoomoneyCurrency = yoomoney.str("currency", "RUB"),
            duckgoEnabled = duckgo.optBoolean("enabled", false),
            duckgoCurrency = duckgo.str("currency", "RUB"),
            cryptoEnabled = crypto.optBoolean("enabled", false),
            cryptoAsset = crypto.str("asset"),
            cryptoNetwork = crypto.str("network"),
            usdRubRate = d.optInt("usdRubRate", 100)
        )
    }

    fun claimPackage(context: Context, packageId: Int) {
        requestJson(context, "POST", "/api/feature-packages/$packageId/claim", JSONObject())
    }

    fun cancelSubscription(context: Context) {
        requestJson(context, "POST", "/api/subscription/cancel", JSONObject())
    }

    fun yoomoneyCheckout(context: Context, packageId: Int?): YoomoneyCheckout {
        val body = JSONObject()
        if (packageId != null) body.put("packageId", packageId)
        val d = requestJson(context, "POST", "/api/subscription/yoomoney/checkout", body)
            .optJSONObject("data") ?: JSONObject()
        return YoomoneyCheckout(
            requestId = d.optInt("requestId"),
            redirectUrl = d.str("redirectUrl"),
            amount = d.str("amount"),
            currency = d.str("currency", "RUB"),
            label = d.str("label"),
            periodDays = d.optInt("periodDays")
        )
    }

    fun duckgoCheckout(context: Context, packageId: Int?): DuckGoCheckout {
        val body = JSONObject()
        if (packageId != null) body.put("packageId", packageId)
        val d = requestJson(context, "POST", "/api/subscription/duckgo/checkout", body)
            .optJSONObject("data") ?: JSONObject()
        return DuckGoCheckout(
            requestId = d.optInt("requestId"),
            redirectUrl = d.str("redirectUrl"),
            amount = d.str("amount"),
            currency = d.str("currency", "RUB"),
            label = d.str("label"),
            periodDays = d.optInt("periodDays")
        )
    }

    fun cryptoCheckout(context: Context, packageId: Int?): CryptoCheckout {
        val body = JSONObject()
        if (packageId != null) body.put("packageId", packageId)
        val d = requestJson(context, "POST", "/api/subscription/crypto/checkout", body)
            .optJSONObject("data") ?: JSONObject()
        return CryptoCheckout(
            requestId = d.optInt("requestId"),
            ref = d.str("ref"),
            address = d.str("address"),
            asset = d.str("asset"),
            network = d.str("network"),
            amount = d.str("amount"),
            note = d.str("note"),
            qrValue = d.str("qrValue")
        )
    }

    fun subscribeManual(
        context: Context,
        methodId: Int,
        txid: String,
        amount: String,
        packageId: Int?,
        screenshot: ByteArray? = null,
        screenshotName: String = "screenshot.jpg",
        screenshotMime: String = "image/jpeg"
    ): PaymentRequest {
        val fields = mutableListOf(
            "methodId" to methodId.toString(),
            "txid" to txid.trim(),
            "amount" to amount.trim()
        )
        if (packageId != null) fields.add("packageId" to packageId.toString())
        val root = requestMultipart(
            context,
            "/api/subscription/subscribe",
            fields,
            screenshot,
            screenshotName,
            screenshotMime
        )
        return parsePaymentRequest(root.optJSONObject("data") ?: JSONObject())
    }

    // ---- parsing ----

    private fun parsePackage(o: JSONObject): FeaturePackage {
        val permissions = mutableListOf<String>()
        o.optJSONArray("permissions")?.let { arr ->
            for (i in 0 until arr.length()) permissions.add(arr.optString(i))
        }
        return FeaturePackage(
            id = o.optInt("id"),
            name = o.str("name"),
            description = o.str("description"),
            priceCents = o.optInt("priceCents"),
            priceDisplay = o.str("priceDisplay"),
            periodDays = o.optInt("periodDays"),
            permissions = permissions,
            reusable = o.optBoolean("reusable", true),
            vpnTrafficLimitMb = o.optInt("vpnTrafficLimitMb"),
            vpnMaxKeys = o.optInt("vpnMaxKeys"),
            vpnOverageRubPerGb = o.optInt("vpnOverageRubPerGb")
        )
    }

    private fun parseGrant(o: JSONObject) = FeatureGrant(
        id = o.optInt("id"),
        packageId = o.intOrNull("packageId"),
        packageName = o.str("packageName"),
        permission = o.str("permission"),
        startsAt = o.str("startsAt"),
        expiresAt = o.strOrNull("expiresAt"),
        status = o.str("status")
    )

    private fun parsePaymentMethod(o: JSONObject) = PaymentMethod(
        id = o.optInt("id"),
        name = o.str("name"),
        currency = o.str("currency"),
        network = o.str("network"),
        walletAddress = o.str("walletAddress")
    )

    private fun parsePaymentRequest(o: JSONObject) = PaymentRequest(
        id = o.optInt("id"),
        methodName = o.str("methodName"),
        amount = o.str("amount"),
        currency = o.str("currency"),
        txid = o.str("txid"),
        status = o.str("status"),
        periodDays = o.optInt("periodDays"),
        packageName = o.strOrNull("packageName"),
        gateway = o.str("gateway", "manual"),
        rejectReason = o.strOrNull("rejectReason"),
        createdAt = o.str("createdAt")
    )

    // ---- http ----

    private fun requestJson(
        context: Context,
        method: String,
        path: String,
        body: JSONObject? = null,
        auth: Boolean = true
    ): JSONObject {
        val base = GoloAiAccount.getServerUrl(context).trim().trimEnd('/')
        val conn = (URL("$base$path").openConnection() as HttpURLConnection)
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 25000
        conn.setRequestProperty("Accept", "application/json")
        if (auth) {
            val token = GoloAiAccount.getToken(context)
            if (!token.isNullOrEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        return readResponse(conn)
    }

    private fun requestMultipart(
        context: Context,
        path: String,
        fields: List<Pair<String, String>>,
        fileBytes: ByteArray?,
        fileName: String,
        fileMime: String
    ): JSONObject {
        val base = GoloAiAccount.getServerUrl(context).trim().trimEnd('/')
        val boundary = "----GOLOAiBoundary${System.currentTimeMillis()}"
        val out = ByteArrayOutputStream()
        fun write(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
        for ((name, value) in fields) {
            write("--$boundary\r\n")
            write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
            write(value)
            write("\r\n")
        }
        if (fileBytes != null) {
            write("--$boundary\r\n")
            write("Content-Disposition: form-data; name=\"screenshot\"; filename=\"$fileName\"\r\n")
            write("Content-Type: $fileMime\r\n\r\n")
            out.write(fileBytes)
            write("\r\n")
        }
        write("--$boundary--\r\n")

        val conn = (URL("$base$path").openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        GoloAiAccount.getToken(context)?.takeIf { it.isNotEmpty() }?.let {
            conn.setRequestProperty("Authorization", "Bearer $it")
        }
        conn.outputStream.use { it.write(out.toByteArray()) }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): JSONObject {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", text.take(500)) }
        if (code !in 200..299) {
            val msg = json.str("error").ifEmpty { json.str("message").ifEmpty { "HTTP $code" } }
            throw HttpStatusException(code, msg)
        }
        return json
    }
}

private fun JSONObject.str(key: String, def: String = ""): String =
    if (isNull(key)) def else optString(key, def)

private fun JSONObject.strOrNull(key: String): String? =
    if (isNull(key)) null else optString(key, "")

private fun JSONObject.intOrNull(key: String): Int? =
    if (isNull(key)) null else optInt(key)
