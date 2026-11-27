package io.github.ricardosrizzatti.obdtelemetria.core.model

/** Regras do VIN. VIN é dado pessoal (P7): só sai do aparelho mascarado. */
object Vin {
    const val LENGTH = 17
    private const val MODEL_YEAR_INDEX = 9
    private const val MANUFACTURER_PREFIX = 3
    private val VALID = Regex("^[A-HJ-NPR-Z0-9]{17}$")

    /** 17 caracteres alfanuméricos maiúsculos, sem `I`, `O` e `Q`. */
    fun isValid(vin: String): Boolean = VALID.matches(vin)

    /** Mantém os 3 primeiros caracteres (fabricante) e o 10º (ano-modelo); o resto vira `*` (Apêndice E.2). */
    fun mask(vin: String): String =
        vin
            .mapIndexed { index, c -> if (index < MANUFACTURER_PREFIX || index == MODEL_YEAR_INDEX) c else '*' }
            .joinToString("")
}
