package com.fluxtv.app.data.xtream

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedInputStream
import java.io.InputStream

/*
 * Reading what Xtream Codes panels answer, the way they answer it. Panels differ in the details, and
 * the reading is lenient: numbers may come as text or as numbers, values may be missing, null or
 * blank, a list may come as an object of its items (from a panel whose PHP turned it into one), and
 * the answer may start with a byte order mark. Shared by the live channels (XtreamClient) and the
 * films and series (XtreamLibrary).
 */

internal val xtreamJson = Json { isLenient = true; ignoreUnknownKeys = true }

/** The value as it is, or null for null and blank. */
internal fun JsonElement?.raw(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.content.takeIf { it.isNotBlank() }
}

internal fun JsonElement?.text(): String? = raw()?.trim()

/** A whole number, from a number or from text; null for anything else. */
internal fun JsonElement?.number(): Long? {
    val text = text() ?: return null
    return text.toLongOrNull() ?: text.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }?.toLong()
}

/** A number with a fraction ("7.4", 7.4, "7,4"); null for anything else. */
internal fun JsonElement?.decimal(): Double? =
    text()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }

/** An id: 12, "12" and 12.0 are all "12"; one that is not a number is kept as it is. */
internal fun JsonElement?.id(): String? {
    val text = text() ?: return null
    return text.toLongOrNull()?.toString()
        ?: text.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it in -9.0E15..9.0E15 }?.toLong()?.toString()
        ?: text
}

internal fun JsonElement?.flag(): Boolean = when (text()?.lowercase()) {
    "1", "true", "yes" -> true
    else -> false
}

/** The items of a list, which panels send as a JSON array or as an object of them; empty for anything else. */
internal fun JsonElement?.items(): Collection<JsonElement> = when (this) {
    is JsonArray -> this
    is JsonObject -> values
    else -> emptyList()
}

/** Skips a UTF-8 byte order mark, which some panels' PHP puts before their JSON. */
internal fun withoutByteOrderMark(input: InputStream): BufferedInputStream {
    val buffered = BufferedInputStream(input)
    buffered.mark(3)
    val bom = ByteArray(3)
    var read = 0
    while (read < 3) {
        val n = buffered.read(bom, read, 3 - read)
        if (n < 0) break
        read += n
    }
    if (read == 3 && bom[0] == 0xEF.toByte() && bom[1] == 0xBB.toByte() && bom[2] == 0xBF.toByte()) return buffered
    buffered.reset()
    return buffered
}

/**
 * The first character of the JSON that [input] holds, past white space, without taking it: '[' for a
 * list, '{' for an object. -1 when there is nothing.
 */
internal fun firstJsonChar(input: BufferedInputStream): Int {
    while (true) {
        input.mark(1)
        val c = input.read()
        if (c < 0) return -1
        if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) continue
        input.reset()
        return c
    }
}

/**
 * Hands [each] the entries of the JSON object that [input] holds, one at a time as they are read,
 * until it says it has enough; the rest is not read. A panel whose PHP turned a list into an object
 * ({"0":{...},"1":{...}}) sends one as long as the list: read whole, a large account's films took tens
 * of megabytes at once.
 *
 * Throws [kotlinx.serialization.SerializationException] or [IllegalArgumentException] for an answer
 * that is not a JSON object, as a whole read does.
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun forEachEntry(input: InputStream, each: (key: String, value: JsonElement) -> Boolean) {
    try {
        xtreamJson.decodeFromStream(EachEntry(each), input)
    } catch (_: Enough) {
    }
}

private class EachEntry(private val each: (String, JsonElement) -> Boolean) : DeserializationStrategy<Unit> {
    override val descriptor: SerialDescriptor = ENTRIES.descriptor

    // As a map is read, without keeping it.
    override fun deserialize(decoder: Decoder) {
        val entries = decoder.beginStructure(descriptor)
        while (true) {
            val keyAt = entries.decodeElementIndex(descriptor)
            if (keyAt == CompositeDecoder.DECODE_DONE) break
            val key = entries.decodeSerializableElement(descriptor, keyAt, String.serializer())
            val value = entries.decodeSerializableElement(descriptor, entries.decodeElementIndex(descriptor), JsonElement.serializer())
            if (!each(key, value)) throw Enough
        }
        entries.endStructure(descriptor)
    }

    private companion object {
        val ENTRIES = MapSerializer(String.serializer(), JsonElement.serializer())
    }
}

/** Ends [forEachEntry] before the end of the answer. */
private object Enough : RuntimeException() {
    private fun readResolve(): Any = Enough
    override fun fillInStackTrace(): Throwable = this
}
