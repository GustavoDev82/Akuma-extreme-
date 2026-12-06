package com.example.catalog

import android.content.Context
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

class CatalogVerificationException(message: String) : SecurityException(message)

class CatalogRepository(private val context: Context) {

  @Volatile private var cached: CatalogBundle? = null

  fun loadCatalog(): CatalogBundle {
    cached?.let { return it }
    val jsonBytes = context.assets.open(CATALOG_PATH).use { it.readBytes() }
    val expectedHash = context.assets.open(HASH_PATH).bufferedReader().use { it.readText().trim().lowercase() }
    val actualHash = sha256Hex(jsonBytes)
    if (actualHash != expectedHash) {
      throw CatalogVerificationException(
        "Hash do catálogo inválido: esperado=$expectedHash atual=$actualHash"
      )
    }
    val bundle = parseCatalogJson(String(jsonBytes, Charsets.UTF_8), actualHash, verified = true)
    cached = bundle
    return bundle
  }

  companion object {
    const val CATALOG_PATH = "catalog/catalog.json"
    const val HASH_PATH = "catalog/catalog.sha256"

    fun sha256Hex(bytes: ByteArray): String {
      val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
      return digest.joinToString("") { "%02x".format(it) }
    }

    fun parseCatalogJson(rawJson: String, sha256: String, verified: Boolean): CatalogBundle {
      val root = JSONObject(rawJson)
      val version = root.optInt("schemaVersion", root.optInt("version", 1))
      val catalogVersion = root.optString("catalogVersion", "1.0.0")

      val rulesObj = root.optJSONObject("engineRules")
      val conflictsArr = rulesObj?.optJSONArray("conflicts")
      val conflicts = mutableListOf<ConflictRule>()
      if (conflictsArr != null) {
        for (i in 0 until conflictsArr.length()) {
          val c = conflictsArr.getJSONObject(i)
          conflicts.add(ConflictRule(c.getString("a"), c.getString("b"), c.getString("winner")))
        }
      }

      val catsArr = root.optJSONArray("categories")
      val categories = mutableListOf<CategoryMeta>()
      if (catsArr != null) {
        for (i in 0 until catsArr.length()) {
          val catObj = catsArr.getJSONObject(i)
          val (titlePt, titleEn) = parseLocalized(catObj, "title")
          val (notePt, noteEn) = parseLocalized(catObj, "note")
          categories.add(
            CategoryMeta(
              id = catObj.getString("id"),
              icon = catObj.optString("icon", "tune"),
              titlePt = titlePt,
              titleEn = titleEn,
              notePt = notePt,
              noteEn = noteEn,
            )
          )
        }
      }

      val tweaksArr = root.getJSONArray("tweaks")
      val tweaks = ArrayList<TweakDefinition>(tweaksArr.length())
      for (i in 0 until tweaksArr.length()) {
        tweaks.add(parseTweak(tweaksArr.getJSONObject(i)))
      }

      val profilesArr = root.getJSONArray("profiles")
      val profiles = ArrayList<ProfileDefinition>(profilesArr.length())
      for (i in 0 until profilesArr.length()) {
        profiles.add(parseProfile(profilesArr.getJSONObject(i)))
      }

      return CatalogBundle(
        version = version,
        catalogVersion = catalogVersion,
        sha256 = sha256,
        verified = verified,
        categories = categories,
        conflicts = conflicts,
        tweaks = tweaks,
        profiles = profiles,
      )
    }

    private fun parseLocalized(obj: JSONObject, key: String): Pair<String, String> {
      val sub = obj.optJSONObject(key)
      if (sub != null) {
        val pt = sub.optString("pt-BR", sub.optString("en", ""))
        val en = sub.optString("en", pt)
        return pt to en
      }
      val ptFlat = obj.optString("${key}_pt", obj.optString(key, ""))
      val enFlat = obj.optString("${key}_en", ptFlat)
      return ptFlat to enFlat
    }

    private fun parseTweak(obj: JSONObject): TweakDefinition {
      val category = TweakCategory.fromId(obj.getString("category"))
        ?: throw IllegalArgumentException("Categoria desconhecida: ${obj.optString("category")}")
      val (titlePt, titleEn) = parseLocalized(obj, "title")
      val (summaryPt, summaryEn) = parseLocalized(obj, "summary")
      val (notesPt, notesEn) = parseLocalized(obj, "notes")
      val (guidePt, guideEn) = parseLocalized(obj, "guide")

      val params = linkedMapOf<String, ParamSpec>()
      val paramsObj = obj.optJSONObject("params")
      if (paramsObj != null) {
        val keys = paramsObj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          val rawVal = paramsObj.get(k)
          if (rawVal is String) {
            params[k] = ParamSpec(name = k, type = rawVal)
          } else if (rawVal is JSONObject) {
            params[k] = ParamSpec(
              name = k,
              type = rawVal.optString("type", "enum"),
              values = jsonArrayToStrings(rawVal.optJSONArray("values")),
              from = rawVal.optString("from", "").ifBlank { null },
              fallback = jsonArrayToStrings(rawVal.optJSONArray("fallback")),
              min = if (rawVal.has("min")) rawVal.getDouble("min") else null,
              max = if (rawVal.has("max")) rawVal.getDouble("max") else null,
              step = if (rawVal.has("step")) rawVal.getDouble("step") else null,
              defaultValue = if (rawVal.has("default")) rawVal.getString("default") else null,
            )
          }
        }
      }

      val computed = linkedMapOf<String, String>()
      val compObj = obj.optJSONObject("computed")
      if (compObj != null) {
        val keys = compObj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          computed[k] = compObj.getString(k)
        }
      }

      val stateList = mutableListOf<StateDescriptor>()
      val stateArr = obj.optJSONArray("state")
      if (stateArr != null) {
        for (i in 0 until stateArr.length()) {
          val s = stateArr.getJSONObject(i)
          val vmObj = s.optJSONObject("valueMap")
          val vm = mutableMapOf<String, String>()
          if (vmObj != null) {
            val vmKeys = vmObj.keys()
            while (vmKeys.hasNext()) {
              val mk = vmKeys.next()
              vm[mk] = vmObj.getString(mk)
            }
          }
          stateList.add(
            StateDescriptor(
              kind = s.getString("kind"),
              ns = s.optString("ns", "").ifBlank { null },
              key = s.optString("key", "").ifBlank { null },
              pkg = s.optString("pkg", "").ifBlank { null },
              valueMap = vm,
            )
          )
        }
      }

      val probeList = mutableListOf<ProbeStep>()
      val probeArr = obj.optJSONArray("probe")
      if (probeArr != null) {
        for (i in 0 until probeArr.length()) {
          val pItem = probeArr.get(i)
          if (pItem is JSONArray) {
            probeList.add(ProbeStep(argv = jsonArrayToStrings(pItem)))
          } else if (pItem is JSONObject) {
            val expObj = pItem.optJSONObject("expect")
            val exp = expObj?.let { ExpectSpec(it.getString("op"), it.optString("value", "")) }
            probeList.add(ProbeStep(argv = jsonArrayToStrings(pItem.getJSONArray("argv")), expect = exp))
          }
        }
      }

      val applyList = mutableListOf<ApplyCommand>()
      val applyArr = obj.optJSONArray("apply")
      if (applyArr != null) {
        for (i in 0 until applyArr.length()) {
          val aItem = applyArr.get(i)
          if (aItem is JSONArray) {
            applyList.add(ApplyCommand(argv = jsonArrayToStrings(aItem), optional = false))
          } else if (aItem is JSONObject) {
            applyList.add(
              ApplyCommand(
                argv = jsonArrayToStrings(aItem.getJSONArray("argv")),
                optional = aItem.optBoolean("optional", false),
              )
            )
          }
        }
      }

      val readSpec = obj.optJSONObject("read")?.let { parseReadSpec(it) }
      val readsList = mutableListOf<ReadSpec>()
      val readsArr = obj.optJSONArray("reads")
      if (readsArr != null) {
        for (i in 0 until readsArr.length()) {
          readsList.add(parseReadSpec(readsArr.getJSONObject(i)))
        }
      }

      val revObj = obj.optJSONObject("revert")
      val revertSpec = if (revObj != null) {
        val vmObj = revObj.optJSONObject("valueMap")
        val vm = mutableMapOf<String, String>()
        if (vmObj != null) {
          val keys = vmObj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            vm[k] = vmObj.getString(k)
          }
        }
        val extraArr = revObj.optJSONArray("extra")
        val extras = mutableListOf<RevertExtra>()
        if (extraArr != null) {
          for (i in 0 until extraArr.length()) {
            val e = extraArr.getJSONObject(i)
            extras.add(
              RevertExtra(
                argv = jsonArrayToStrings(e.getJSONArray("argv")),
                onlyIfApplied = e.optBoolean("onlyIfApplied", true),
              )
            )
          }
        }
        RevertSpec(
          mode = revObj.optString("mode", "none"),
          commands = jsonArrayToCmdList(revObj.optJSONArray("commands")),
          template = jsonArrayToStrings(revObj.optJSONArray("template")),
          valueMap = vm,
          defaultIfEmpty = revObj.optString("defaultIfEmpty", "").ifBlank { null },
          extra = extras,
        )
      } else {
        RevertSpec(mode = obj.optString("revertType", "none"), commands = jsonArrayToCmdList(obj.optJSONArray("revert")))
      }

      val mergeObj = obj.optJSONObject("merge")
      val mergeSpec = mergeObj?.let {
        MergeSpec(
          group = it.getString("group"),
          base = jsonArrayToStrings(it.getJSONArray("base")),
          flag = it.getString("flag"),
          param = it.getString("param"),
          tail = jsonArrayToStrings(it.optJSONArray("tail")),
          requiresMode = it.optString("requiresMode", "").ifBlank { null },
        )
      }

      val confirmObj = obj.optJSONObject("confirm")
      val confirmSpec = confirmObj?.let {
        val (msgPt, msgEn) = parseLocalized(it, "message")
        ConfirmSpec(
          seconds = it.optInt("seconds", 0),
          autoRevert = it.optBoolean("autoRevert", false),
          messagePt = msgPt,
          messageEn = msgEn,
        )
      }

      val reqObj = obj.optJSONObject("requires")
      val requiresSpec = reqObj?.let {
        RequiresSpec(
          charging = it.optBoolean("charging", false),
          thermalMax = it.optString("thermalMax", "").ifBlank { null },
        )
      }

      val refParams = linkedMapOf<String, String>()
      val refParamsObj = obj.optJSONObject("refParams")
      if (refParamsObj != null) {
        val keys = refParamsObj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          refParams[k] = refParamsObj.getString(k)
        }
      }

      return TweakDefinition(
        id = obj.getString("id"),
        category = category,
        type = obj.optString("type", "setting"),
        titlePt = titlePt,
        titleEn = titleEn,
        summaryPt = summaryPt,
        summaryEn = summaryEn,
        notesPt = notesPt,
        notesEn = notesEn,
        guidePt = guidePt,
        guideEn = guideEn,
        scope = obj.getString("scope"),
        privilege = obj.getString("privilege"),
        risk = obj.getString("risk"),
        minSdk = obj.getInt("minSdk"),
        oem = jsonArrayToStrings(obj.getJSONArray("oem")),
        confidence = obj.getString("confidence"),
        validated = obj.getBoolean("validated"),
        experimental = obj.optBoolean("experimental", false),
        sessionOnly = obj.optBoolean("sessionOnly", false),
        restartApp = obj.optBoolean("restartApp", false),
        timeoutMs = obj.optLong("timeoutMs", 5000L),
        requires = requiresSpec,
        confirm = confirmSpec,
        params = params,
        computed = computed,
        state = stateList,
        valueMode = obj.optString("valueMode", "").ifBlank { null },
        onExisting = obj.optString("onExisting", "").ifBlank { null },
        probe = probeList,
        apply = applyList,
        read = readSpec,
        reads = readsList,
        revert = revertSpec,
        merge = mergeSpec,
        ref = obj.optString("ref", "").ifBlank { null },
        refParams = refParams,
        resultSource = obj.optString("resultSource", "").ifBlank { null },
      )
    }

    private fun parseReadSpec(obj: JSONObject): ReadSpec {
      val expObj = obj.optJSONObject("expect")
      val exp = expObj?.let { ExpectSpec(it.getString("op"), it.optString("value", "")) }
      return ReadSpec(
        argv = jsonArrayToStrings(obj.getJSONArray("argv")),
        parser = obj.optString("parser", "raw"),
        expect = exp,
        fixtureCapture = obj.optBoolean("fixtureCapture", false),
      )
    }

    private fun parseProfile(obj: JSONObject): ProfileDefinition {
      val (titlePt, titleEn) = parseLocalized(obj, "title")
      val itemsArr = obj.getJSONArray("items")
      val items = ArrayList<ProfileItemSpec>(itemsArr.length())
      for (i in 0 until itemsArr.length()) {
        val itObj = itemsArr.getJSONObject(i)
        val pObj = itObj.optJSONObject("params")
        val pMap = mutableMapOf<String, String>()
        if (pObj != null) {
          val keys = pObj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            pMap[k] = pObj.getString(k)
          }
        }
        val tweakId = itObj.optString("tweak", itObj.optString("id", ""))
        items.add(ProfileItemSpec(tweakId, pMap))
      }
      return ProfileDefinition(
        id = obj.getString("id"),
        titlePt = titlePt,
        titleEn = titleEn,
        items = items,
        userDefined = obj.optBoolean("userDefined", false),
      )
    }

    private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
      if (arr == null) return emptyList()
      return List(arr.length()) { idx -> arr.getString(idx) }
    }

    private fun jsonArrayToCmdList(arr: JSONArray?): List<List<String>> {
      if (arr == null) return emptyList()
      return List(arr.length()) { idx -> jsonArrayToStrings(arr.getJSONArray(idx)) }
    }
  }
}
