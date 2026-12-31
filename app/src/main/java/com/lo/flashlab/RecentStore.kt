package com.lo.flashlab

import android.content.Context
import com.lo.flashlab.engine.Adjustments
import org.json.JSONArray
import org.json.JSONObject

data class RecentEdit(val uri: String, val filter: String, val adj: Adjustments,
                      val rotation: Float, val aspect: Float?, val time: Long)

object RecentStore {
    private const val KEY = "recent_edits"
    fun load(ctx: Context): List<RecentEdit> {
        val raw = ctx.getSharedPreferences("flashlab", Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val a = o.optJSONObject("adj") ?: JSONObject()
            RecentEdit(o.optString("uri"), o.optString("filter", "RICOH"),
                Adjustments(a.optDouble("exposure").toFloat(), a.optDouble("contrast").toFloat(),
                    a.optDouble("saturation").toFloat(), a.optDouble("temperature").toFloat(),
                    a.optDouble("highlights").toFloat(), a.optDouble("shadows").toFloat(),
                    a.optDouble("sharpness").toFloat(), a.optDouble("grain").toFloat(),
                    a.optDouble("vignette").toFloat(), a.optDouble("flash", 70.0).toFloat(),
                    a.optDouble("strength", 100.0).toFloat()),
                o.optDouble("rotation").toFloat(),
                if (o.has("aspect") && !o.isNull("aspect")) o.optDouble("aspect").toFloat() else null,
                o.optLong("time"))
        }.filter { it.uri.isNotEmpty() }
    }
    fun save(ctx: Context, edit: RecentEdit) {
        val list = (listOf(edit) + load(ctx).filter { it.uri != edit.uri }).take(12)
        val arr = JSONArray()
        for (e in list) {
            val a = JSONObject().put("exposure", e.adj.exposure).put("contrast", e.adj.contrast)
                .put("saturation", e.adj.saturation).put("temperature", e.adj.temperature)
                .put("highlights", e.adj.highlights).put("shadows", e.adj.shadows)
                .put("sharpness", e.adj.sharpness).put("grain", e.adj.grain)
                .put("vignette", e.adj.vignette).put("flash", e.adj.flashIntensity)
                .put("strength", e.adj.filterStrength)
            arr.put(JSONObject().put("uri", e.uri).put("filter", e.filter).put("adj", a)
                .put("rotation", e.rotation).put("aspect", e.aspect ?: JSONObject.NULL).put("time", e.time))
        }
        ctx.getSharedPreferences("flashlab", Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }
}
