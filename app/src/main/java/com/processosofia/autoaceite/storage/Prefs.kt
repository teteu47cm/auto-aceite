package com.processosofia.autoaceite.storage

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.OfferData

object Prefs {
    private const val FILE = "autoaceite_prefs"
    private const val KEY_CONFIG = "filter_config"
    private const val KEY_HISTORICO = "historico"
    private const val MAX_HISTORICO = 100

    private val gson = Gson()

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ── Config ────────────────────────────────────────────────────────────────

    fun saveConfig(ctx: Context, config: FilterConfig) {
        sp(ctx).edit().putString(KEY_CONFIG, gson.toJson(config)).apply()
    }

    fun loadConfig(ctx: Context): FilterConfig {
        val json = sp(ctx).getString(KEY_CONFIG, null) ?: return FilterConfig()
        return try { gson.fromJson(json, FilterConfig::class.java) } catch (e: Exception) { FilterConfig() }
    }

    // ── Histórico de ofertas ──────────────────────────────────────────────────

    fun addOferta(ctx: Context, oferta: OfferData) {
        val lista = loadHistorico(ctx).toMutableList()
        lista.add(0, oferta)
        if (lista.size > MAX_HISTORICO) lista.subList(MAX_HISTORICO, lista.size).clear()
        sp(ctx).edit().putString(KEY_HISTORICO, gson.toJson(lista)).apply()
    }

    fun loadHistorico(ctx: Context): List<OfferData> {
        val json = sp(ctx).getString(KEY_HISTORICO, null) ?: return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<OfferData>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) { emptyList() }
    }

    fun clearHistorico(ctx: Context) {
        sp(ctx).edit().remove(KEY_HISTORICO).apply()
    }

    /** Atualiza o registro de um timestamp específico (ex.: override manual via swipe). */
    fun atualizarOferta(ctx: Context, timestampMs: Long, nova: OfferData) {
        val lista = loadHistorico(ctx).toMutableList()
        val idx = lista.indexOfFirst { it.timestampMs == timestampMs }
        if (idx >= 0) {
            lista[idx] = nova
            sp(ctx).edit().putString(KEY_HISTORICO, gson.toJson(lista)).apply()
        }
    }
}
