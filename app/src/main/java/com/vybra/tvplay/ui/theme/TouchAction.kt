package com.vybra.tvplay.ui.theme

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Capa táctil para los componentes de TV Material (1.0.0-alpha10):
 * sus Surface/Button solo responden al control remoto (foco + tecla),
 * no a toques. Este modifier agrega la respuesta al tacto sin tocar
 * el comportamiento con control remoto: en una TV no hay eventos
 * táctiles, así que no cambia nada ahí; en un celular o tablet,
 * tocar el elemento ejecuta la misma acción que el OK del control.
 */
fun Modifier.touchAction(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
): Modifier = this.pointerInput(onClick, onLongClick) {
    detectTapGestures(
        onTap = { onClick() },
        onLongPress = onLongClick?.let { lc -> { _: Offset -> lc() } },
    )
}
