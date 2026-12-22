// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <array>

#include "Common/CommonTypes.h"

namespace TeknoParrotJvsState
{
constexpr std::size_t SNAPSHOT_SIZE = 64;
using Snapshot = std::array<u8, SNAPSHOT_SIZE>;

// Returns the current legacy TeknoParrot JVS StateView snapshot. Windows reads the named shared
// memory mapping. Android combines the TPUI-owned shared page with input supplied directly by the
// companion's touch/gamepad layer.
bool ReadSnapshot(Snapshot* snapshot);

#ifdef _WIN32
bool ReadWindowsSnapshot(Snapshot* snapshot, const char* name);
#endif

#ifdef ANDROID
bool SetInputPageFileDescriptor(int fd);
void ClearInputPage();
void SetOverlayButton(u32 button, bool pressed);
void SetOverlayAxis(u32 axis, float value, bool active);
void ClearOverlayInput();
#endif
}  // namespace TeknoParrotJvsState
