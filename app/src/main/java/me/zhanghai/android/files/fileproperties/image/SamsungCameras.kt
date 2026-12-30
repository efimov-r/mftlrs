/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.image

import kotlin.math.abs
import kotlin.math.roundToInt

// Какой камерой телефона Samsung снято фото и с каким зумом. Объектив (LensModel) Samsung в EXIF не пишет, но пишет его
// физическое фокусное и диафрагму, а они у камер одного телефона разные. Зум — не камера: в темноте и вблизи телефон
// снимает другой камерой и обрезает кадр

// zoom — кратность самого объектива к основному, а не зум, с которым снято; у фронтальной её нет
internal sealed interface SamsungCamera {
    val zoom: Double?

    data class UltraWide(override val zoom: Double) : SamsungCamera

    data object Main : SamsungCamera {
        override val zoom = 1.0
    }

    data class Telephoto(override val zoom: Double) : SamsungCamera

    // У Fold — и на обложке, и внутри: по EXIF их надёжно не различить
    data object Front : SamsungCamera {
        override val zoom = null
    }
}

// zoom — выбранный при съёмке; null — по EXIF его не узнать
internal data class SamsungShot(val camera: SamsungCamera, val zoom: Double?) {
    // Зум, если он не такой, как у камеры. Меньше не бывает: обрезка кадр только сужает, а «телефото» 1,1× у S20 и S21 без
    // неё пишет 1
    val zoomUnlikeCamera: Double?
        get() {
            val cameraZoom = camera.zoom ?: return null
            return zoom?.takeIf { zoomTenths(it) > zoomTenths(cameraZoom) }
        }
}

// Зум показываем с одним знаком после запятой — так же его и сравниваем
internal fun zoomTenths(zoom: Double): Int = (zoom * 10).roundToInt()

// null — телефон или камера не из таблицы: лучше ничего, чем неверная камера
internal fun samsungShot(
    make: String?,
    model: String?,
    focalLength: Double?,
    fNumber: Double?,
    focalLength35mm: Int?,
    digitalZoomRatio: Double?,
): SamsungShot? {
    focalLength ?: return null
    val phone = samsungPhone(make, model) ?: return null
    val camera = phone.lenses.firstOrNull { it.matches(focalLength, fNumber) }?.camera ?: return null
    return SamsungShot(camera, shotZoom(camera, phone.hasCroppedEquivalent, focalLength35mm, digitalZoomRatio))
}

// С S25 и Fold7 эквивалент 35 мм — уже с обрезкой, а DigitalZoomRatio считается от объектива. Раньше наоборот: эквивалент
// у объектива постоянный, а DigitalZoomRatio — сам зум; но у сверхширокой там 1 и при 0,6×, и при 1× вблизи
private fun shotZoom(
    camera: SamsungCamera,
    hasCroppedEquivalent: Boolean,
    focalLength35mm: Int?,
    digitalZoomRatio: Double?,
): Double? {
    val cameraZoom = camera.zoom ?: return null
    val zoom = when {
        hasCroppedEquivalent -> focalLength35mm?.let { it / MAIN_EQUIVALENT }
        camera is SamsungCamera.UltraWide -> null
        else -> digitalZoomRatio
    }
    return zoom?.takeIf { it >= cameraZoom * MIN_CROP } // намного меньше кратности камеры — тег испорчен, бывает и 0
}

// По названию или коду модели; make и model — из EXIF или из Build
internal fun samsungPhone(make: String?, model: String?): SamsungPhone? {
    if (!make?.trim().equals("samsung", true) || model == null) return null
    val name = MODEL_NAME.matchEntire(model.trim())?.groupValues?.get(1)
    val code = model.trim().withoutHyphens()
    return SAMSUNG_PHONES.firstOrNull { phone ->
        phone.name.equals(name, true) || phone.codes.any { code.startsWith(it.withoutHyphens(), true) }
    }
}

// Японский код пишут и как «SC-51A», и как «SC51Aa»
private fun String.withoutHyphens(): String = replace("-", "")

internal class SamsungPhone(
    val name: String,
    val codes: List<String>,
    vararg val lenses: SamsungLens,
    val hasCroppedEquivalent: Boolean = false, // как записан зум — shotZoom
)

internal class SamsungLens(val camera: SamsungCamera, val focalLength: Double, val fNumber: Double) {
    // Без диафрагмы хватает фокусного; есть и другая — это не та камера
    fun matches(focalLength: Double, fNumber: Double?): Boolean =
        abs(this.focalLength - focalLength) <= LENS_TOLERANCE &&
            (fNumber == null || abs(this.fNumber - fNumber) <= LENS_TOLERANCE)
}

// Одну и ту же камеру пишут как 2.2 и 2.22, 1.7 и 1.74, 5.5 и 5.54; разные у одного телефона отличаются от 0,4 мм
private const val LENS_TOLERANCE = 0.06

// Эквивалент основной камеры у всех телефонов с hasCroppedEquivalent, мм
private const val MAIN_EQUIVALENT = 23.0

// Запас на «телефото» 1,1× у S20 и S21: без обрезки оно пишет 1
private const val MIN_CROP = 0.9

// «Galaxy S23 Ultra», «Samsung Galaxy S25», «Samsung S23 Ultra», «Galaxy S21 5G»
private val MODEL_NAME = Regex("""(?:Samsung )?(?:Galaxy )?(.+?)(?: 5G)?""", RegexOption.IGNORE_CASE)

private fun ultraWide(focalLength: Double, fNumber: Double, zoom: Double = 0.6) =
    SamsungLens(SamsungCamera.UltraWide(zoom), focalLength, fNumber)

private fun main(focalLength: Double, fNumber: Double) = SamsungLens(SamsungCamera.Main, focalLength, fNumber)

private fun telephoto(focalLength: Double, fNumber: Double, zoom: Double = 3.0) =
    SamsungLens(SamsungCamera.Telephoto(zoom), focalLength, fNumber)

private fun front(focalLength: Double, fNumber: Double) = SamsungLens(SamsungCamera.Front, focalLength, fNumber)

// Galaxy S и Z Fold, анонсированные с 2020 года. В EXIF до S22 и Fold4 — обычно код модели с буквами региона в конце, в
// Японии — свой (SC-…, SCG…), дальше — название; в Build — всегда код. Фокусное и диафрагма — из EXIF снимков (Wikimedia
// Commons), фронтальные большей частью — из базы Camera FV-5; S24 Ultra проверен на телефоне. Кратность — по
// эквивалентам в EXIF без обрезки: 13 мм к 23 — 0,6×, к 24–26 — 0,5×; телефото S20, S20+, S21 и S21+ — 28 мм к 26, «3×» у
// них только обрезкой. «По характеристикам» — фокусное взято у соседней модели с такой же камерой. Камеры без
// подтверждённого фокусного не внесены. У S21 Ultra в базе две фронтальные, 3.8 f/2.2 и 2.6 f/2.0, — взята первая, как у
// S20 Ultra и S22 Ultra. У Fold4 и Fold6 фокусное фронтальных — из базы, диафрагма 2.2 — по характеристикам
internal val SAMSUNG_PHONES = listOf(
    SamsungPhone(
        "S10 Lite", listOf("SM-G770"),
        ultraWide(1.74, 2.2, zoom = 0.5), main(4.6, 2.0), front(3.8, 2.2), // нет: макро
    ),
    SamsungPhone(
        "S20", listOf("SM-G980", "SM-G981", "SC-51A", "SCG01"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(5.9, 2.0, zoom = 1.1), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S20+", listOf("SM-G985", "SM-G986", "SC-52A", "SCG02"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(5.9, 2.0, zoom = 1.1), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S20 Ultra", listOf("SM-G988", "SCG03"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(7.0, 1.8), telephoto(19.0, 3.5, zoom = 4.0), front(3.8, 2.2),
    ),
    SamsungPhone(
        "S20 FE", listOf("SM-G780", "SM-G781"),
        ultraWide(1.74, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(7.12, 2.4), front(3.72, 2.2),
    ),
    SamsungPhone(
        "S21", listOf("SM-G991", "SC-51B", "SCG09"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(5.9, 2.0, zoom = 1.1), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S21+", listOf("SM-G996", "SCG10"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(5.9, 2.0, zoom = 1.1), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S21 Ultra", listOf("SM-G998", "SC-52B"),
        ultraWide(2.2, 2.2, zoom = 0.5), main(6.7, 1.8), telephoto(9.0, 2.4), telephoto(30.6, 4.9, zoom = 10.0),
        front(3.8, 2.2),
    ),
    SamsungPhone(
        "S21 FE", listOf("SM-G990"),
        ultraWide(1.74, 2.2, zoom = 0.5), main(5.4, 1.8), telephoto(7.12, 2.4), front(3.75, 2.2),
    ),
    SamsungPhone(
        "S22", listOf("SM-S901", "SC-51C", "SCG13"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S22+", listOf("SM-S906"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S22 Ultra", listOf("SM-S908", "SC-52C", "SCG14"),
        ultraWide(2.2, 2.2), main(6.4, 1.8), telephoto(7.9, 2.4), telephoto(27.2, 4.9, zoom = 10.0), front(3.8, 2.2),
    ),
    SamsungPhone(
        "S23", listOf("SM-S911", "SC-51D", "SCG19"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S23+", listOf("SM-S916"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S23 Ultra", listOf("SM-S918", "SC-52D", "SCG20"),
        ultraWide(2.2, 2.2), main(6.3, 1.7), telephoto(7.9, 2.4), telephoto(27.2, 4.9, zoom = 10.0), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S23 FE", listOf("SM-S711", "SCG24"),
        ultraWide(1.74, 2.2), main(5.54, 1.8), telephoto(7.12, 2.4), front(3.21, 2.4),
    ),
    SamsungPhone(
        "S24", listOf("SM-S921", "SC-51E", "SCG25"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S24+", listOf("SM-S926"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S24 Ultra", listOf("SM-S928", "SC-52E", "SCG26"),
        ultraWide(2.2, 2.2), main(6.3, 1.7), telephoto(7.9, 2.4), telephoto(18.6, 3.4, zoom = 5.0), front(3.3, 2.2),
    ),
    SamsungPhone(
        "S24 FE", listOf("SM-S721", "SCG30"),
        ultraWide(1.74, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.21, 2.4),
    ),
    SamsungPhone(
        "S25", listOf("SM-S931", "SC-51F", "SCG31"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2),
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S25+", listOf("SM-S936"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(3.3, 2.2), // фронтальная — по характеристикам
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S25 Ultra", listOf("SM-S938", "SC-52F", "SCG32"),
        ultraWide(2.2, 1.9), main(6.3, 1.7), telephoto(7.9, 2.4), telephoto(18.6, 3.4, zoom = 5.0),
        front(3.3, 2.2), // фронтальная — по характеристикам
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S25 Edge", listOf("SM-S937"),
        ultraWide(2.2, 2.2), main(6.3, 1.7), // нет: фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S25 FE", listOf("SM-S731"),
        ultraWide(1.74, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), // нет: фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S26", listOf("SM-S942", "SC-51G", "SCG36"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), // нет: фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S26+", listOf("SM-S947", "SC-52G", "SCG38"),
        ultraWide(2.2, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), // нет: фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S26 Ultra", listOf("SM-S948", "SC-53G", "SCG37"),
        ultraWide(2.2, 1.9), main(6.5, 1.4), telephoto(7.0, 2.4), telephoto(18.6, 2.9, zoom = 5.0), // нет: фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "S26 FE", listOf("SM-S741"),
        main(5.54, 1.8), telephoto(7.12, 2.4), // нет: сверхширокая, фронтальная
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "Z Fold2", listOf("SM-F916", "SCG05"),
        ultraWide(1.74, 2.2, zoom = 0.5), main(5.0, 1.8), telephoto(6.0, 2.4, zoom = 2.0), front(3.3, 2.2),
    ),
    SamsungPhone(
        "Z Fold3", listOf("SM-F926", "SC-55B", "SCG11"),
        ultraWide(1.74, 2.2, zoom = 0.5), main(5.0, 1.8), telephoto(6.0, 2.4, zoom = 2.0),
        front(3.3, 2.2), front(3.3, 1.8),
    ),
    SamsungPhone(
        "Z Fold4", listOf("SM-F936", "SC-55C", "SCG16"),
        ultraWide(1.74, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(2.9, 2.2), front(2.9, 1.8),
    ),
    SamsungPhone(
        "Z Fold5", listOf("SM-F946", "SC-55D", "SCG22"),
        ultraWide(1.74, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), front(2.9, 2.2), front(2.9, 1.8),
    ),
    SamsungPhone(
        "Z Fold6", listOf("SM-F956", "SC-55E", "SCG28"),
        ultraWide(1.7, 2.2), main(5.4, 1.8), telephoto(7.0, 2.4), // телефото — по характеристикам
        front(2.9, 2.2), front(2.9, 1.8),
    ),
    SamsungPhone("Z Fold Special Edition", listOf("SM-F958")), // камер нет: данных не нашли
    SamsungPhone(
        "Z Fold7", listOf("SM-F966", "SC-56F", "SCG34"),
        ultraWide(2.2, 2.2), main(6.25, 1.7), telephoto(7.0, 2.4), front(2.67, 2.2),
        hasCroppedEquivalent = true,
    ),
    SamsungPhone("Z TriFold", listOf("SM-F968")), // камер нет: данных не нашли
    SamsungPhone(
        "Z Fold8", listOf("SM-F971", "SC-57G", "SCG41"),
        main(5.4, 1.8), // нет: сверхширокая, фронтальные; телефото у него нет
        hasCroppedEquivalent = true,
    ),
    SamsungPhone(
        "Z Fold8 Ultra", listOf("SM-F976", "SC-56G", "SCG39"),
        main(6.25, 1.7), // нет: сверхширокая, телефото, фронтальные
        hasCroppedEquivalent = true, // снимков с зумом не видели: как у Fold8
    ),
)
