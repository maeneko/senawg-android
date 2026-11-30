package org.maeneko.senawg.ui

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.routing.ANDROID_CAPABILITIES
import org.maeneko.senawg.core.routing.BlockRouting
import org.maeneko.senawg.core.routing.Final
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.ROUTING_NAME
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.SimpleKind
import org.maeneko.senawg.core.routing.SimpleRouting
import org.maeneko.senawg.core.routing.exportBundle
import org.maeneko.senawg.data.ProfileResult
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.data.RoutingProfilesStore
import org.maeneko.senawg.data.SettingsStore
import org.maeneko.senawg.data.appJson

/** «Конфигурация» without the screen: the chip's text, the name's checks, how a typed entry lands in a list, the JSON. */
class RoutingConfigTest {
    private val lists = RoutingSettings(
        mode = RoutingMode.LISTS,
        through = RoutingList(listOf("example.com", "# для дома", "suffix:shop.example.org"), listOf("org.telegram.messenger")),
        bypass = RoutingList(listOf("ya.ru")),
        block = BlockRouting(listOf("ads.example.com")),
        `final` = Final.DIRECT,
    )

    private fun jsonObjectOf(text: String) = appJson.parseToJsonElement(text) as JsonObject

    // ------------------------------------------------------------ the chip

    @Test fun theChipNamesTheSetInForce() {
        assertEquals("Набор: Дом", chipSummary(lists, "Дом", ANDROID_CAPABILITIES).text)
        assertTrue(chipSummary(lists, "Дом", ANDROID_CAPABILITIES).on)
        // Without a set the chip is the summary of the rules themselves.
        assertEquals(org.maeneko.senawg.core.routing.routingChip(lists, ANDROID_CAPABILITIES), chipSummary(lists, null, ANDROID_CAPABILITIES))
        // A name of spaces is no name at all.
        assertEquals(chipSummary(lists, null, ANDROID_CAPABILITIES).text, chipSummary(lists, "  ", ANDROID_CAPABILITIES).text)
    }

    @Test fun onlyTheNameOfTheChipIsCut() {
        assertEquals("Набор:" to "Дом", splitChip("Набор: Дом"))
        assertEquals("Набор:" to "Дачный посёлок и ещё", splitChip("Набор: Дачный посёлок и ещё"))
        assertEquals("Всё через VPN" to null, splitChip("Всё через VPN"))
    }

    // ------------------------------------------------------------ manual edits

    /** A settings store and a set store side by side, as the application has them, with «Дом» in force. */
    private fun storesWithTheSetInForce(): Pair<SettingsStore, RoutingProfilesStore> {
        val dir = java.nio.file.Files.createTempDirectory("routing-config").toFile()
        val settings = SettingsStore(dir)
        val profiles = RoutingProfilesStore(dir)
        settings.update { it.copy(routing = lists, activeRoutingSet = "Дом") }
        profiles.save("Дом", lists)
        profiles.setActive("Дом")
        return settings to profiles
    }

    @Test fun anEditTheStoreRefusesLeavesTheSetInForce() {
        val (settings, profiles) = storesWithTheSetInForce()
        // «e» is a line still being typed: the store keeps the rules it had, so nothing has changed at all.
        val taken = applyManualRouting(settings, profiles) {
            it.copy(through = it.through.copy(sites = it.through.sites + "e"))
        }
        assertFalse(taken)
        assertEquals(lists, settings.current().routing)
        assertEquals("Дом", settings.current().activeRoutingSet)
        assertEquals("Дом", profiles.active())
    }

    @Test fun aTakenEditTakesTheSetOutOfForce() {
        val (settings, profiles) = storesWithTheSetInForce()
        val taken = applyManualRouting(settings, profiles) {
            it.copy(through = it.through.copy(sites = it.through.sites + "new.example.com"))
        }
        assertTrue(taken)
        assertTrue(settings.current().routing.through.sites.contains("new.example.com"))
        assertNull(settings.current().activeRoutingSet)
        assertNull(profiles.active())
    }

    @Test fun anEditThatChangesNothingTouchesNothing() {
        val (settings, profiles) = storesWithTheSetInForce()
        // The same rules handed back by a field that was focused and left: no change, no question, the set stands.
        val taken = applyManualRouting(settings, profiles) { it }
        assertFalse(taken)
        assertEquals(lists, settings.current().routing)
        assertEquals("Дом", settings.current().activeRoutingSet)
        assertEquals("Дом", profiles.active())
    }

    // ------------------------------------------------------------ the name

    @Test fun theNameIsCheckedAgainstTheOtherSets() {
        assertEquals("Введите имя набора", profileNameProblem("   ", null, emptyList()))
        assertNull(profileNameProblem("Дом", null, listOf("Работа")))
        assertEquals("Набор с таким именем уже есть", profileNameProblem("дом", null, listOf("Дом")))
        assertEquals("Набор с таким именем уже есть", profileNameProblem(" ДОМ ", null, listOf("Дом")))
        // Renaming a set to itself, in any case, is no duplicate.
        assertNull(profileNameProblem("дом", "Дом", listOf("Дом", "Работа")))
        assertEquals("Набор с таким именем уже есть", profileNameProblem("Работа", "Дом", listOf("Дом", "Работа")))
    }

    // ------------------------------------------------------------ a new set

    @Test fun anImportedFileSuggestsItsName() {
        // The export's own name carries nothing about the rules: the prefix, the day and the extension leave no name.
        assertEquals("Импорт", importedSetName("senawg-routing-2026-11-27.json"))
        assertEquals("Импорт", importedSetName("senawg-routing-2026-11-27"))
        assertEquals("Импорт", importedSetName(null))
        assertEquals("Импорт", importedSetName("   "))
        assertEquals("Импорт", importedSetName("  .json"))
        // What a person wrote beside the day is the name, trimmed; case is the person's own.
        assertEquals("дом", importedSetName("senawg-routing-2026-11-27-дом.json"))
        assertEquals("home", importedSetName("  home.json  "))
        assertEquals("HOME", importedSetName("HOME.JSON"))
        assertEquals("работа 2", importedSetName("senawg-routing-2026-11-27-работа 2.json"))
        // A file name past the store's limit is cut, so the import is never refused on save for it.
        assertEquals(40, importedSetName("x".repeat(60) + ".json").length)
    }

    @Test fun anImportedNameTakenByAnotherSetIsRefusedLikeAnyOther() {
        assertEquals(
            "Набор с таким именем уже есть",
            profileNameProblem(importedSetName("senawg-routing-2026-11-27-дом.json"), null, listOf("Дом")),
        )
        assertNull(profileNameProblem(importedSetName("senawg-routing-2026-11-27-работа.json"), null, listOf("Дом")))
    }

    @Test fun anImportedSetOpensAsAFormOfTheFilesRules() {
        val form = importedSetForm(lists, "дом")
        assertEquals("дом", form.name)
        // A new set: there is nothing of it to replace, and nothing typed yet.
        assertNull(form.original)
        assertFalse(form.dirty)
        // The keyboard stays down: the name is given and the lists are what the form was opened to look at.
        assertTrue(form.focusedOnce)
        assertEquals(lists.through, form.through)
        assertEquals(lists.bypass, form.bypass)
        assertEquals(lists.block.sites, form.block)
        // «Сохранить» keeps the file's rules whole, `final` included.
        assertEquals(lists, form.routing(form.name))
    }

    @Test fun anImportedOrderedSetKeepsItsRules() {
        val ordered = lists.copy(
            mode = RoutingMode.RULES,
            through = RoutingList(), bypass = RoutingList(), block = BlockRouting(),
            rules = listOf(org.maeneko.senawg.core.routing.AdvancedRule("Мои", RouteAction.PROXY, listOf("suffix:example.com"))),
        )
        val form = importedSetForm(ordered, "дом")
        assertTrue(form.listsEmpty)
        assertTrue(form.rulesMode)
        assertEquals(ordered, form.routing(form.name))
    }

    // ------------------------------------------------------------ an entry

    @Test fun aSiteIsNormalizedAndANoteIsKeptAsItIs() {
        assertEquals(Entry.Site("example.com"), parseEntry("Example.COM ", RouteAction.PROXY))
        assertEquals(Entry.Site("# для дома"), parseEntry("  # для дома  ", RouteAction.PROXY))
        assertEquals(Entry.Site("shop.example.org"), parseEntry("*.shop.example.org", RouteAction.DIRECT))
        assertEquals(Entry.Site("203.0.113.0/24"), parseEntry("203.0.113.0/24", RouteAction.BLOCK))
        assertEquals(Entry.Empty, parseEntry("  ", RouteAction.PROXY))
    }

    @Test fun aPrefixIsThePersonsAndStaysAsTyped() {
        assertEquals(Entry.Site("suffix:example.com"), parseEntry("suffix:example.com", RouteAction.PROXY))
        assertEquals(Entry.Site("keyword:ads"), parseEntry("keyword:ads", RouteAction.BLOCK))
        assertTrue((parseEntry("keyword:x", RouteAction.PROXY) as Entry.Err).message.contains("Ключевое слово"))
        assertTrue((parseEntry("exa mple.com", RouteAction.PROXY) as Entry.Err).message.startsWith("Не похоже на сайт"))
    }

    @Test fun anApplicationGoesIntoTheTwoListsThatHaveThem() {
        assertEquals(Entry.App("org.telegram.messenger"), parseEntry("processName:org.telegram.messenger", RouteAction.PROXY))
        assertEquals(Entry.App("org.telegram.messenger"), parseEntry("processName: org.telegram.messenger", RouteAction.DIRECT))
        assertEquals("Приложения здесь не блокируются", (parseEntry("processName:org.telegram.messenger", RouteAction.BLOCK) as Entry.Err).message)
    }

    @Test fun aRepeatInTheSameListIsRefusedAndInAnotherIsAWordOfWarning() {
        val entry = Entry.Site("example.com")
        assertEquals("Уже есть в этом списке", entryProblem(entry, RouteAction.PROXY, listOf("Example.com"), emptyList(), lists.through, lists.bypass, lists.block.sites))
        assertNull(entryProblem(entry, RouteAction.PROXY, listOf("other.com"), emptyList(), lists.through, lists.bypass, lists.block.sites))
        assertEquals("Через VPN", otherListWith("example.com", RouteAction.DIRECT, lists.through, lists.bypass, lists.block.sites))
        assertEquals("В обход VPN", otherListWith("ya.ru", RouteAction.BLOCK, lists.through, lists.bypass, lists.block.sites))
        assertNull(otherListWith("ads.example.com", RouteAction.PROXY, lists.through, lists.bypass, lists.block.sites))
    }

    // ------------------------------------------------------------ the lists of a set

    @Test fun theHeaderCountsSitesAndApplicationsApartFromNotes() {
        assertEquals("2 сайта, 1 приложение", listCountText(listOf("a.com", "# note", "b.com"), listOf("x.y")))
        assertEquals("1 заметка", listCountText(listOf("# only a note"), emptyList()))
        assertEquals("0", listCountText(emptyList(), emptyList()))
        assertEquals("3 сайта", listCountText(listOf("a.com", "b.com", "c.com"), emptyList()))
    }

    @Test fun theSimpleSetIsLaidOutByTheActionItsKindNames() {
        val simple = RoutingSettings(mode = RoutingMode.SIMPLE, simple = SimpleRouting(SimpleKind.ONLY, listOf("a.com", "b.com"), listOf("x.y")))
        assertEquals(FormLists(RoutingList(listOf("a.com", "b.com"), listOf("x.y")), RoutingList(), emptyList()), listsOf(simple))
        val blocking = RoutingSettings(mode = RoutingMode.SIMPLE, simple = SimpleRouting(SimpleKind.BLOCK, listOf("ads.example")))
        assertEquals(emptyList<String>(), listsOf(blocking).through.sites)
        assertEquals(listOf("ads.example"), listsOf(blocking).block)
    }

    @Test fun anOrderedSetKeepsItsRulesWhileItsListsStayEmpty() {
        val ordered = lists.copy(
            mode = RoutingMode.RULES,
            through = RoutingList(), bypass = RoutingList(), block = BlockRouting(),
            rules = listOf(org.maeneko.senawg.core.routing.AdvancedRule("Мои", RouteAction.PROXY, listOf("suffix:example.com"))),
        )
        val saved = routingOfForm(ordered, "Дом", RoutingList(), RoutingList(), emptyList())
        assertEquals(RoutingMode.RULES, saved.mode)
        assertEquals(ordered.rules, saved.rules)
        // The set's name stays the set's: the routing keeps its own fixed label.
        assertEquals(ROUTING_NAME, saved.name)
        // A list typed into puts the lists in force instead.
        val edited = routingOfForm(ordered, "Дом", RoutingList(listOf("a.com")), RoutingList(), emptyList())
        assertEquals(RoutingMode.LISTS, edited.mode)
        assertEquals(listOf("a.com"), edited.through.sites)
    }

    @Test fun savingASetUnderANameDoesNotRenameTheRouting() {
        val saved = routingOfForm(lists, "Home", RoutingList(listOf("a.com")), RoutingList(), emptyList())
        assertEquals(ROUTING_NAME, saved.name)
        // The name of the set lives in the store, next to the routing, not inside it.
        val dir = java.nio.file.Files.createTempDirectory("routing-config").toFile()
        val profiles = RoutingProfilesStore(dir)
        assertEquals(ProfileResult.Ok, profiles.save("Home", saved))
        assertEquals("Home", profiles.current().single().name)
        assertEquals(ROUTING_NAME, profiles.current().single().routing.name)
    }

    @Test fun aSimpleSetTurnsIntoItsListsAndLosesTheDoubledSites() {
        val simple = RoutingSettings(mode = RoutingMode.SIMPLE, simple = SimpleRouting(SimpleKind.EXCEPT, listOf("a.com")))
        val saved = routingOfForm(simple, "Дом", RoutingList(listOf("a.com")), RoutingList(), emptyList())
        assertEquals(RoutingMode.LISTS, saved.mode)
        assertEquals(emptyList<String>(), saved.simple.sites)
        assertEquals(listOf("a.com"), saved.through.sites)
    }

    // ------------------------------------------------------------ the JSON

    @Test fun theJsonIsTheRoutingAsItIsStored() {
        val text = routingJsonText(lists)
        // The routing's own name is no field of «Продвинутый»: there is nothing to type it into. Rule names stay.
        assertFalse(text.contains("\"name\""))
        val back = parseRoutingJson(text)
        assertTrue(back is JsonResult.Ok)
        assertEquals(lists, (back as JsonResult.Ok).routing)
        // Typed by hand, without the fields the writer adds: still the same rules.
        val typed = """
            {"name":"Default","mode":"lists","final":"direct",
             "simple":{"kind":"except","sites":[]},
             "through":{"sites":["example.com"],"apps":[]},
             "bypass":{"sites":[],"apps":[]},
             "block":{"sites":[]},"rules":[]}
        """.trimIndent()
        val rules = (parseRoutingJson(typed) as JsonResult.Ok).routing
        assertEquals(listOf("example.com"), rules.through.sites)
        assertEquals(Final.DIRECT, rules.`final`)
        // A name typed into the text is not a refusal and not a name: it is dropped.
        assertEquals(ROUTING_NAME, rules.name)
    }

    @Test fun aNameTypedIntoTheJsonIsIgnoredByTheSettings() {
        val dir = java.nio.file.Files.createTempDirectory("routing-config").toFile()
        val settings = SettingsStore(dir)
        settings.update { it.copy(routing = lists) }
        val typed = routingJsonText(lists).replaceFirst("{", "{\n  \"name\": \"Чужое\",")
        val applied = (parseRoutingJson(typed) as JsonResult.Ok).routing
        assertEquals(ROUTING_NAME, applied.name)
        settings.update { it.copy(routing = applied) }
        assertEquals(ROUTING_NAME, settings.current().routing.name)
        // And the file keeps it: the name is written from the model, not from the text of the editor.
        settings.flush()
        assertEquals(ROUTING_NAME, SettingsStore(dir).current().routing.name)
    }

    @Test fun aNameInAnImportedFileIsIgnoredByTheSettings() {
        val dir = java.nio.file.Files.createTempDirectory("routing-config").toFile()
        val settings = SettingsStore(dir)
        settings.update { it.copy(routing = lists) }
        val text = exportBundle(lists, exportedAt = 1_700_000_000_000L)
            .replace("\"name\": \"$ROUTING_NAME\"", "\"name\": \"Чужое\"")
        val imported = (parseRoutingFile("home.json", text.toByteArray()) as FileResult.Ok).routing
        assertEquals(ROUTING_NAME, imported.name)
        assertEquals(lists, imported)
        settings.update { it.copy(routing = imported) }
        assertEquals(ROUTING_NAME, settings.current().routing.name)
    }

    @Test fun aBrokenJsonSaysWhereItBroke() {
        val broken = parseRoutingJson("{\n  \"final\": \"proxy\",\n  \"mode\": \"lists\"\n")
        assertTrue(broken is JsonResult.Err)
        assertNotNull((broken as JsonResult.Err).line)
        assertNotNull(broken.column)
        // A JSON array is not a routing object.
        assertEquals("Правила маршрутизации — объект JSON", (parseRoutingJson("[1, 2]") as JsonResult.Err).message)
        // A routing object whose lines make no sense is refused as a whole.
        assertEquals(
            "Не похоже на правила: проверьте final, mode и списки",
            (parseRoutingJson("""{"final":"proxy","mode":"lists","simple":{"kind":"except","sites":[]},"through":{"sites":["exa mple.com"],"apps":[]},"bypass":{"sites":[],"apps":[]},"block":{"sites":[]},"rules":[]}""") as JsonResult.Err).message,
        )
    }

    @Test fun theLineOfARefusalIsMarkedWhole() {
        assertEquals(0..2, lineSelection("abc\ndef", 1))
        assertEquals(4..6, lineSelection("abc\ndef", 2))
        assertTrue(lineSelection("", 1).isEmpty())
        assertEquals(1 to 1, placeOf("abc", 0))
        assertEquals(2 to 1, placeOf("a\nbc", 2))
        assertEquals(2 to 2, placeOf("a\nbc", 3))
    }

    // ------------------------------------------------------------ the files

    private fun bundle(vararg lines: String): String {
        val routing = lists.copy(through = RoutingList(lines.toList()), bypass = RoutingList(), block = BlockRouting())
        return exportBundle(routing, exportedAt = 1_700_000_000_000L)
    }

    @Test fun ourBundleIsReadBackAndTheRulesAreTheSame() {
        val text = exportBundle(lists, exportedAt = 1_700_000_000_000L)
        val result = parseRoutingFile("senawg-routing.json", text.toByteArray())
        assertTrue(result is FileResult.Ok)
        assertEquals(lists, (result as FileResult.Ok).routing)
        assertEquals("senawg-routing.json", result.name)
        // And the bare routing object, as the desktop also writes it.
        assertTrue(parseRoutingFile("home.json", routingJsonText(lists).toByteArray()) is FileResult.Ok)
    }

    @Test fun aFileFromANewerVersionIsRefusedWhole() {
        val newer = """{"format":"senawg-routing","version":2,"routing":${routingJsonText(lists)}}"""
        assertEquals(
            "Файл сохранён другой версией SenAWG — обновите приложение",
            (parseRoutingFile("newer.json", newer.toByteArray()) as FileResult.Err).message,
        )
        assertEquals(
            "В файле нет правил маршрутизации",
            (parseRoutingFile("empty.json", """{"format":"senawg-routing","version":1}""".toByteArray()) as FileResult.Err).message,
        )
    }

    @Test fun theFirstBadLineIsNamedWithItsList() {
        val result = parseRoutingFile("home.json", bundle("ok.example.com", "exa mple.com").toByteArray())
        val message = (result as FileResult.Err).message
        assertTrue(message, message.startsWith("Строка 2 в «Через VPN»"))
    }

    @Test fun onlyAJsonOfSanityIsTaken() {
        assertEquals("Нужен файл .json", (parseRoutingFile("rules.txt", bundle("a.example.com").toByteArray()) as FileResult.Err).message)
        assertEquals("Файл больше 1 МБ", (parseRoutingFile("big.json", ByteArray(ROUTING_FILE_MAX + 1)) as FileResult.Err).message)
        assertTrue((parseRoutingFile("bad.json", "{".toByteArray()) as FileResult.Err).message.startsWith("Не удалось разобрать JSON"))
        // A file manager that does not know the name is still taken by its content.
        assertTrue(parseRoutingFile(null, bundle("a.example.com").toByteArray()) is FileResult.Ok)
    }

    // ------------------------------------------------------------ files in the app's own shape

    @Test fun theExportedNameCarriesTheDay() {
        assertEquals("senawg-routing-2026-11-27.json", exportName(java.time.LocalDate.of(2026, 11, 27)))
    }

    @Test fun theBundleIsTheDesktopsFormat() {
        val text = exportBundle(lists, exportedAt = 1_700_000_000_000L)
        val document = jsonObjectOf(text)
        assertEquals("senawg-routing", document["format"].toString().trim('"'))
        assertEquals("1", document["version"].toString())
        // The desktop's reader expects the moment of writing; a file without it is taken too, but ours always carries it.
        assertEquals("1700000000000", document["exportedAt"].toString())
        assertTrue(document["routing"] is JsonObject)
        assertEquals(ROUTING_NAME, (document["routing"] as JsonObject)["name"].toString().trim('"'))
        assertFalse(text.contains("\"null\""))
    }

    @Test fun aFileWithoutAnExportDateIsStillTaken() {
        val without = """{"format":"senawg-routing","version":1,"routing":${routingJsonText(lists)}}"""
        assertTrue(parseRoutingFile("home.json", without.toByteArray()) is FileResult.Ok)
    }

    @Test fun aBrokenFileNamesTheLineAndTheCharacter() {
        val broken = parseRoutingFile("bad.json", "{\n  \"final\": \"proxy\",\n}".toByteArray()) as FileResult.Err
        assertTrue(broken.message, broken.message.startsWith("Не удалось разобрать JSON"))
        assertTrue(broken.message, broken.message.contains("Строка "))
        assertTrue(broken.message, broken.message.contains("символ "))
    }

    @Test fun theNoticeAboutUnreadRulesIsShownOnlyWhileTheyAreUnread() {
        assertNull(rulesUnreadNotice(false))
        assertEquals(
            "Правила из файла настроек не прочитаны и сохранены как есть. Они заменятся, когда вы сохраните новые.",
            rulesUnreadNotice(true),
        )
    }

    // ------------------------------------------------------------ the add field of a new set

    @Test fun aHalfTypedLineIsNoChangeAndAWholeOneIs() {
        // «Enter» leaves an empty line the model drops: the field's text must not be taken back for that.
        val form = newSetForm(RoutingSettings())
        form.type(RouteAction.PROXY, "example.com")
        assertEquals("example.com", form.addText(RouteAction.PROXY))
        form.add(RouteAction.PROXY, Entry.Site("example.com"))
        assertEquals(listOf("example.com"), form.through.sites)
        assertEquals("", form.addText(RouteAction.PROXY))
        assertFalse(form.listsEmpty)
    }

    // ------------------------------------------------------------ «По умолчанию» в списке

    @Test fun theDefaultRowIsFirstAndThereEvenWithNoSets() {
        val only = routingRows(lists, null, emptyList())
        assertEquals(1, only.size)
        assertEquals(ROUTING_NAME, only.single().name)
        assertNull(only.single().profile)
        assertTrue(only.single().active)

        val dir = java.nio.file.Files.createTempDirectory("routing-config").toFile()
        val profiles = RoutingProfilesStore(dir)
        assertEquals(ProfileResult.Ok, profiles.save("Дом", lists))
        assertEquals(ProfileResult.Ok, profiles.save("Работа", lists.copy(mode = RoutingMode.RULES)))
        val rows = routingRows(lists, "Работа", profiles.current())
        assertEquals(ROUTING_NAME, rows.first().name)
        assertNull(rows.first().profile)
        assertFalse(rows.first().active)
        assertEquals(listOf("Дом", "Работа"), rows.drop(1).map { it.name })
        assertFalse(rows[1].active)
        assertTrue(rows[2].active)
        // A saved set keeps its own line: when it was saved.
        assertTrue(rows[1].subtitle, rows[1].subtitle.startsWith("сохранён "))
    }

    @Test fun aPresetRowSaysWhatItsRulesHoldInsteadOfWhenItWasSaved() {
        val rows = routingRows(
            lists,
            null,
            listOf(RoutingProfile("Россия", 1L, lists)),
            presets = setOf("Россия"),
        )
        // A set that came with the application was never saved by the person: its line is the summary of its rules.
        assertEquals("4 сайта · 1 приложение", rows.single { it.profile != null }.subtitle)
        // The name is matched trimmed and in any case, as the store matches set names.
        val otherCase = routingRows(lists, null, listOf(RoutingProfile(" россия ", 1L, lists)), presets = setOf("Россия"))
        assertEquals("4 сайта · 1 приложение", otherCase.single { it.profile != null }.subtitle)
    }

    @Test fun anOrdinarySetStillSaysWhenItWasSaved() {
        val rows = routingRows(lists, null, listOf(RoutingProfile("Работа", 1L, lists)), presets = setOf("Россия"))
        assertTrue(rows.single { it.profile != null }.subtitle.startsWith("сохранён "))
    }

    @Test fun aPresetRenamedByThePersonSaysWhenItWasSaved() {
        // The rules may still be the preset's, but the name is the person's: it is their set now.
        val rows = routingRows(lists, null, listOf(RoutingProfile("Моё", 1L, lists)), presets = setOf("Россия"))
        assertTrue(rows.single { it.profile != null }.subtitle.startsWith("сохранён "))
    }

    @Test fun theDefaultRowIsActiveOnlyWithoutASet() {
        assertTrue(defaultRowActive(null))
        assertTrue(defaultRowActive("  "))
        assertFalse(defaultRowActive("Дом"))
        // A name in another case is still that set, and the default row is not in force.
        val rows = routingRows(lists, "дом", listOf(RoutingProfile("Дом", 1L, lists)))
        assertFalse(rows.first().active)
        assertTrue(rows.single { it.profile != null }.active)
    }

    @Test fun theDefaultRowSaysWhatTheRulesHold() {
        // Comments are not rules and are not counted; sites of all three lists and both sets of applications are.
        assertEquals("4 сайта · 1 приложение", defaultRulesSummary(lists))
        assertEquals("правила не заданы", defaultRulesSummary(RoutingSettings()))
        // Ordered rules are counted as rules, and only the ones switched on.
        val ordered = lists.copy(
            mode = RoutingMode.RULES,
            rules = listOf(
                org.maeneko.senawg.core.routing.AdvancedRule("Мои", RouteAction.PROXY, listOf("suffix:example.com")),
                org.maeneko.senawg.core.routing.AdvancedRule("Старые", RouteAction.DIRECT, listOf("ya.ru"), enabled = false),
            ),
        )
        assertEquals("1 правило", defaultRulesSummary(ordered))
        assertEquals("правила не заданы", defaultRulesSummary(RoutingSettings(mode = RoutingMode.RULES)))
    }

    @Test fun aTapOnTheDefaultRowTakesTheSetOutOfForceAndKeepsTheRules() {
        val (settings, profiles) = storesWithTheSetInForce()
        val rules = settings.current().routing
        assertTrue(clearActiveRoutingSet(settings, profiles))
        assertNull(settings.current().activeRoutingSet)
        assertNull(profiles.active())
        // The rules themselves did not move, and the set itself is still saved.
        assertEquals(rules, settings.current().routing)
        assertEquals(listOf("Дом"), profiles.current().map { it.name })
    }

    @Test fun aTapOnTheAlreadyActiveDefaultRowWritesNothing() {
        val (settings, profiles) = storesWithTheSetInForce()
        // The set stops being named first: now «По умолчанию» is the row in force.
        assertTrue(clearActiveRoutingSet(settings, profiles))
        val rules = settings.current().routing
        assertFalse(clearActiveRoutingSet(settings, profiles))
        assertNull(settings.current().activeRoutingSet)
        assertNull(profiles.active())
        assertEquals(rules, settings.current().routing)
    }

    @Test fun aTapOnTheDefaultRowUnderTheVpnIsIgnored() {
        val (settings, profiles) = storesWithTheSetInForce()
        assertFalse(clearActiveRoutingSet(settings, profiles, locked = true))
        assertEquals("Дом", settings.current().activeRoutingSet)
        assertEquals("Дом", profiles.active())
        assertEquals(lists, settings.current().routing)
    }

    // ------------------------------------------------------------ the rules are frozen under a live VPN

    @Test fun theRulesAreFrozenWhileTheVpnIsUp() {
        assertFalse(routingLocked(null, false))
        // A tunnel the manager already names, and the moment before it does: both freeze the rules.
        assertTrue(routingLocked("t1", false))
        assertTrue(routingLocked(null, true))
    }
}
