package org.maeneko.senawg.core.routing

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/** The routing section of golden.json: what the desktop's routingRules.ts and netNames.ts answer, word for word. */
class RoutingGoldenTest {
    private val routing: JsonObject = Json.parseToJsonElement(
        javaClass.classLoader!!.getResourceAsStream("golden.json")!!.readBytes().toString(Charsets.UTF_8),
    ).jsonObject["routing"]!!.jsonObject
    private val json = Json { encodeDefaults = true; explicitNulls = false }
    private val caps = RoutingCapabilities(process = true, ruleset = false)

    private fun JsonElement.obj() = jsonObject
    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content

    private fun issues(list: List<LineIssue>): JsonElement = buildJsonArray {
        for (i in list) add(buildJsonObject { put("line", i.line); put("text", i.text); put("message", i.message) })
    }

    private fun toJson(v: Any?): JsonElement = json.parseToJsonElement(
        when (v) {
            is RoutingConfig -> json.encodeToString(v)
            is RoutingSettings -> json.encodeToString(v)
            else -> error("no encoder")
        },
    )

    @Test fun lines() {
        for (c in routing["lines"]!!.jsonArray) {
            val input = c.obj().str("input")
            val expected = c.obj()["result"]!!.obj()
            val actual = parseRoutingLine(input)
            val rule = expected["rule"]
            if (rule == null || rule is JsonNull) assertEquals("rule for «$input»", null, actual.rule)
            else {
                assertEquals("kind of «$input»", rule.obj().str("kind"), toJson2(actual.rule!!.first))
                assertEquals("value of «$input»", rule.obj().str("value"), actual.rule.second)
            }
            assertEquals("error for «$input»", expected["error"]?.jsonPrimitive?.content, actual.error)
        }
    }

    private fun toJson2(kind: RuleKind): String = json.encodeToString(kind).trim('"')

    @Test fun sites() {
        for (c in routing["sites"]!!.jsonArray) {
            val input = c.obj().str("input")
            val expected = c.obj()["result"]!!.obj()
            val actual = parseSites(input)
            assertEquals("sites of «$input»", expected["sites"]!!.jsonArray.map { it.jsonPrimitive.content }, actual.sites)
            assertEquals("errors of «$input»", expected["errors"], issues(actual.errors))
        }
    }

    @Test fun domains() {
        for (c in routing["domains"]!!.jsonArray) {
            val e = c.obj()["result"]
            assertEquals("domain «${c.obj().str("input")}»", if (e is JsonNull) null else e!!.jsonPrimitive.content, normalizeDomain(c.obj().str("input")))
        }
    }

    @Test fun nets() {
        for (c in routing["nets"]!!.jsonArray) {
            val input = c.obj().str("input")
            val e = c.obj()["result"]!!.obj()
            val actual = parseIpOrCidr(input)
            if (e["ok"]!!.jsonPrimitive.boolean) assertEquals("net «$input»", NetParse.Ok(e.str("value")), actual)
            else assertEquals("net «$input»", NetParse.Err(e.str("error")), actual)
        }
    }

    @Test fun settings() {
        for ((name, entry) in routing["settings"]!!.obj()) {
            val e = entry.obj()
            val inputObject = e["input"]!!.obj()
            val input = json.decodeFromString<RoutingSettings>(json.encodeToString(JsonObject.serializer(), inputObject))
            val parsed = parseRouting(input)
            val pe = e["parsed"]!!.obj()
            assertEquals("$name final", pe.str("final"), parsed.`final`.name.lowercase())
            assertEquals("$name rules", pe["rules"], toJson(RoutingConfig(parsed.`final`, parsed.rules)).obj()["rules"])
            assertEquals("$name siteErrors", pe["siteErrors"], issues(parsed.siteErrors))
            for (a in RouteAction.entries) assertEquals("$name errors ${a.name}", pe["errors"]!!.obj()[a.name.lowercase()], issues(parsed.errors.getValue(a)))
            assertEquals("$name ruleErrors", pe["ruleErrors"], JsonArray(parsed.ruleErrors.map(::issues)))

            val resolved = resolveRouting(input, caps)
            val re = e["resolved"]
            if (re == null || re is JsonNull) assertEquals("$name resolved", null, resolved) else assertEquals("$name resolved", re, toJson(resolved))
            assertEquals("$name unsupported", e["unsupported"]!!.jsonArray.map { it.obj()["reason"]!!.jsonPrimitive.content },
                unsupportedRules(parsed.rules, caps).map { it.reason })
            val inert = e["inert"]
            assertEquals("$name inert", if (inert is JsonNull) null else inert!!.jsonPrimitive.content, inertRouting(resolved)?.name?.lowercase())
            val sum = routingSummary(input, caps)
            assertEquals("$name summary text", withAndroidName(e["summary"]!!.obj().str("text"), inputObject), sum.text)
            assertEquals("$name summary on", e["summary"]!!.obj()["on"]!!.jsonPrimitive.boolean, sum.on)
            assertEquals("$name key", e.str("key"), routingKey(input))
            assertEquals("$name rulesFromLists", e["rulesFromLists"]!!.jsonArray.map { c -> c.obj()["lines"]!!.jsonArray.map { it.jsonPrimitive.content } }, rulesFromLists(input).map { it.lines })
            val fromSimple = e["listsFromSimple"]
            val actual = listsFromSimple(input)
            if (fromSimple == null || fromSimple is JsonNull) assertEquals("$name listsFromSimple", null, actual)
            else {
                assertEquals("$name listsFromSimple final", fromSimple.obj().str("final"), actual!!.`final`.name.lowercase())
                assertEquals("$name listsFromSimple through", groupText(fromSimple.obj(), "through"), actual.list(RouteAction.PROXY))
                assertEquals("$name listsFromSimple bypass", groupText(fromSimple.obj(), "bypass"), actual.list(RouteAction.DIRECT))
                assertEquals("$name listsFromSimple block", groupText(fromSimple.obj(), "block"), actual.list(RouteAction.BLOCK))
            }
        }
    }

    @Test fun sanitize() {
        for ((i, c) in routing["sanitize"]!!.jsonArray.withIndex()) {
            val e = c.obj()["result"]
            val actual = sanitizeRouting(c.obj()["input"])
            if (e == null || e is JsonNull) assertEquals("sanitize #$i", null, actual)
            // The name is the interface's label on Android, not a rule the desktop's golden pins: the reader ignores a
            // file's own name on purpose, so the rest of the shape is what the two sides have to agree on.
            else assertEquals(
                "sanitize #$i",
                JsonObject(e.jsonObject - "name"),
                JsonObject(withoutAndroidExtras(toJson(actual)).jsonObject - "name"),
            )
        }
    }

    /**
     * The desktop's summary begins with the routing's name («Мой набор · 4 правила»). Android's name is a fixed interface
     * label, so the golden's own name is swapped for ours before the texts are compared.
     */
    private fun withAndroidName(text: String, input: JsonObject): String {
        val desktop = (input["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return text
        return if (text.startsWith("$desktop · ")) ROUTING_NAME + text.removePrefix(desktop) else text
    }

    /** A golden group (`through`/`bypass`/`block`) as the text the Android editor reads it by. */
    private fun groupText(from: JsonObject, key: String): String {
        val group = from[key]?.jsonObject ?: return ""
        val sites = group["sites"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        val apps = group["apps"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        return (sites + apps.map { "processName:$it" }).joinToString("\n")
    }

    /** The desktop's golden has no Android-only `simple.apps`; the written shape has no other extras. */
    private fun withoutAndroidExtras(json: JsonElement): JsonElement {
        val obj = json.jsonObject
        val simple = obj["simple"]?.jsonObject
        if (simple != null && simple["apps"]?.jsonArray?.isEmpty() == true) {
            return JsonObject(obj + ("simple" to JsonObject(simple - "apps")))
        }
        return json
    }
}
