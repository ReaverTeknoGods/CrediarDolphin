// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

object TeknoParrotJvsInput {
    const val BUTTON_COIN = 0
    const val BUTTON_START = 1
    const val BUTTON_UP = 2
    const val BUTTON_DOWN = 3
    const val BUTTON_LEFT = 4
    const val BUTTON_RIGHT = 5
    const val BUTTON_1 = 6
    const val BUTTON_2 = 7
    const val BUTTON_3 = 8
    const val BUTTON_4 = 9
    const val BUTTON_5 = 10
    const val BUTTON_6 = 11
    const val BUTTON_SERVICE = 12
    const val BUTTON_TEST = 13
    const val BUTTON_7 = 14
    const val BUTTON_8 = 15
    const val BUTTON_9 = 16

    const val AXIS_X = 0
    const val AXIS_Y = 1
    const val AXIS_GAS = 2
    const val AXIS_BRAKE = 3

    external fun setInputPageFileDescriptor(fd: Int): Boolean
    external fun clearInputPage()
    external fun setOverlayButton(button: Int, pressed: Boolean)
    external fun setOverlayAxis(axis: Int, value: Float, active: Boolean)
    external fun clearOverlayInput()
}
