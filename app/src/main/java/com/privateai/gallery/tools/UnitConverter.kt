package com.privateai.gallery.tools

/**
 * Common unit conversions for cooking, distance, temperature, weight, time.
 * Each supported group has a base unit; conversion goes value→base→target.
 * Temperature is special-cased because it's not a pure scale factor.
 */
object UnitConverter {

    data class Result(val value: Double, val unit: String)

    fun convert(value: Double, from: String, to: String): Result {
        val fromKey = normalize(from)
        val toKey = normalize(to)
        if (fromKey == toKey) return Result(value, toKey)

        // Temperature path.
        val fromTemp = TEMP_TO_CELSIUS[fromKey]
        val toTemp = CELSIUS_TO_TEMP[toKey]
        if (fromTemp != null && toTemp != null) {
            return Result(toTemp(fromTemp(value)), toKey)
        }

        // Scalar groups.
        for (group in SCALAR_GROUPS) {
            val fromFactor = group[fromKey]
            val toFactor = group[toKey]
            if (fromFactor != null && toFactor != null) {
                val baseValue = value * fromFactor
                return Result(baseValue / toFactor, toKey)
            }
        }
        throw IllegalArgumentException("can't convert from '$from' to '$to'")
    }

    private fun normalize(unit: String): String = unit.trim().lowercase()
        .removeSuffix("s") // crude plural handling: "cups" -> "cup", "kilometers" -> "kilometer"
        .let { ALIASES[it] ?: it }

    private val ALIASES = mapOf(
        // Volume (base = milliliter).
        "tablespoon" to "tbsp", "teaspoon" to "tsp",
        "fl oz" to "floz", "fluid ounce" to "floz",
        "milliliter" to "ml", "millilitre" to "ml",
        "liter" to "l", "litre" to "l",
        // Weight (base = gram).
        "gram" to "g",
        "kilogram" to "kg", "kilo" to "kg",
        "ounce" to "oz",
        "pound" to "lb",
        // Distance (base = meter).
        "meter" to "m", "metre" to "m",
        "kilometer" to "km", "kilometre" to "km",
        "centimeter" to "cm", "centimetre" to "cm",
        "millimeter" to "mm", "millimetre" to "mm",
        "inch" to "in", "inche" to "in", // stripped plural can leave "inche"
        "foot" to "ft", "feet" to "ft", "fee" to "ft",
        "yard" to "yd",
        "mile" to "mi",
        // Time (base = second).
        "second" to "sec",
        "minute" to "min",
        "hour" to "hr",
        "day" to "day",
        // Temperature.
        "celsius" to "c", "centigrade" to "c",
        "fahrenheit" to "f",
        "kelvin" to "k",
    )

    // Each map: unit → multiplier to the group's base unit.
    private val VOLUME = mapOf(
        "ml" to 1.0,
        "l" to 1000.0,
        "tsp" to 4.92892,
        "tbsp" to 14.7868,
        "cup" to 240.0,
        "floz" to 29.5735,
        "pint" to 473.176,
        "quart" to 946.353,
        "gallon" to 3785.41,
    )
    private val WEIGHT = mapOf(
        "g" to 1.0,
        "kg" to 1000.0,
        "mg" to 0.001,
        "oz" to 28.3495,
        "lb" to 453.592,
    )
    private val DISTANCE = mapOf(
        "m" to 1.0,
        "km" to 1000.0,
        "cm" to 0.01,
        "mm" to 0.001,
        "in" to 0.0254,
        "ft" to 0.3048,
        "yd" to 0.9144,
        "mi" to 1609.34,
    )
    private val TIME = mapOf(
        "sec" to 1.0,
        "min" to 60.0,
        "hr" to 3600.0,
        "day" to 86400.0,
    )

    private val SCALAR_GROUPS = listOf(VOLUME, WEIGHT, DISTANCE, TIME)

    private val TEMP_TO_CELSIUS = mapOf<String, (Double) -> Double>(
        "c" to { it },
        "f" to { (it - 32.0) * 5.0 / 9.0 },
        "k" to { it - 273.15 },
    )
    private val CELSIUS_TO_TEMP = mapOf<String, (Double) -> Double>(
        "c" to { it },
        "f" to { it * 9.0 / 5.0 + 32.0 },
        "k" to { it + 273.15 },
    )
}
