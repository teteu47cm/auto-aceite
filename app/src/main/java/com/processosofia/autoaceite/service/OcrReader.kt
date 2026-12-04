package com.processosofia.autoaceite.service

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * OCR on-device (ML Kit, offline) para ler o card de oferta do Uber, que NÃO
 * expõe texto pela árvore de acessibilidade (renderizado em Surface/canvas).
 */
object OcrReader {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    data class Linha(val texto: String, val box: Rect)

    class Resultado(val linhas: List<Linha>) {
        val textos: List<String> = linhas.map { it.texto }

        /** Retorna a caixa da primeira linha que contém alguma das palavras. */
        fun boxDe(palavras: List<String>): Rect? =
            linhas.firstOrNull { l -> palavras.any { l.texto.contains(it, ignoreCase = true) } }?.box
    }

    fun processar(bitmap: Bitmap, callback: (Resultado?) -> Unit) {
        val img = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(img)
            .addOnSuccessListener { visionText ->
                val linhas = mutableListOf<Linha>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        linhas.add(Linha(line.text, box))
                    }
                }
                callback(Resultado(linhas))
            }
            .addOnFailureListener { callback(null) }
    }
}
