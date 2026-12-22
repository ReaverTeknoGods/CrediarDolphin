// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

#include "Core/HW/TeknoParrotJvsState.h"

#include <algorithm>
#include <array>
#include <cstring>
#include <mutex>

#ifdef _WIN32
#include <windows.h>
#endif

#ifdef ANDROID
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

namespace TeknoParrotJvsState
{
#ifdef _WIN32
bool ReadWindowsSnapshot(Snapshot* snapshot, const char* name)
{
  // TPUI owns the mapping. Creating or retaining it here leaves the last buttons pressed
  // after the sender exits, and overrides standalone controls even without a launcher.
  if (!snapshot)
    return false;

  snapshot->fill(0);
  const HANDLE mapping = OpenFileMappingA(FILE_MAP_READ, FALSE, name);
  if (!mapping)
    return false;

  void* const view = MapViewOfFile(mapping, FILE_MAP_READ, 0, 0, SNAPSHOT_SIZE);
  CloseHandle(mapping);
  if (!view)
    return false;

  std::memcpy(snapshot->data(), view, snapshot->size());
  UnmapViewOfFile(view);
  return true;
}
#endif

#ifdef ANDROID
namespace
{
constexpr std::size_t INPUT_PAGE_SIZE = 4096;
constexpr std::size_t CONTROL_OFFSET = 8;
constexpr std::size_t ANALOG_OFFSET = 12;
constexpr std::size_t COIN_OFFSET = 32;

std::mutex s_state_mutex;
void* s_input_page = nullptr;
u32 s_overlay_control = 0;
bool s_overlay_coin = false;
std::array<float, 4> s_overlay_axes{};
std::array<bool, 4> s_overlay_axis_active{};

constexpr std::array<u32, 17> BUTTON_MASKS = {
    0,          // Coin is stored separately at offset 32.
    0x00000002, // Start
    0x00000800, // Up
    0x00002000, // Down
    0x00000400, // Left
    0x00001000, // Right
    0x00000004, // Button 1
    0x00000020, // Button 2
    0x00000200, // Button 3
    0x00080000, // Button 4
    0x00100000, // Button 5
    0x00200000, // Button 6
    0x00000040, // Service
    0x00000001, // Test
    0x00400000, // Button 7
    0x08000000, // Button 8
    0x10000000, // Button 9
};

u8 AxisToByte(u32 axis, float value)
{
  if (axis < 2)
    return static_cast<u8>((std::clamp(value, -1.0f, 1.0f) + 1.0f) * 127.5f);

  return static_cast<u8>(std::clamp(value, 0.0f, 1.0f) * 255.0f);
}
}  // namespace
#endif

bool ReadSnapshot(Snapshot* snapshot)
{
  if (!snapshot)
    return false;

#ifdef _WIN32
  return ReadWindowsSnapshot(snapshot, "TeknoParrot_JvsState");
#elif defined(ANDROID)
  std::lock_guard lock(s_state_mutex);
  if (s_input_page)
    std::memcpy(snapshot->data(), s_input_page, snapshot->size());
  else
    snapshot->fill(0);

  u32 control = 0;
  std::memcpy(&control, snapshot->data() + CONTROL_OFFSET, sizeof(control));
  control |= s_overlay_control;
  std::memcpy(snapshot->data() + CONTROL_OFFSET, &control, sizeof(control));

  if (s_overlay_coin)
  {
    const u32 coin = 1;
    std::memcpy(snapshot->data() + COIN_OFFSET, &coin, sizeof(coin));
  }

  for (u32 axis = 0; axis < s_overlay_axes.size(); ++axis)
  {
    if (s_overlay_axis_active[axis])
      (*snapshot)[ANALOG_OFFSET + axis] = AxisToByte(axis, s_overlay_axes[axis]);
  }
  return s_input_page != nullptr || s_overlay_control != 0 || s_overlay_coin ||
         std::ranges::any_of(s_overlay_axis_active, [](bool active) { return active; });
#else
  snapshot->fill(0);
  return false;
#endif
}

#ifdef ANDROID
bool SetInputPageFileDescriptor(int fd)
{
  if (fd < 0)
    return false;

  const int owned_fd = dup(fd);
  if (owned_fd < 0)
    return false;

  struct stat file_status = {};
  if (fstat(owned_fd, &file_status) != 0 ||
      file_status.st_size < static_cast<decltype(file_status.st_size)>(INPUT_PAGE_SIZE))
  {
    close(owned_fd);
    return false;
  }

  void* const page = mmap(nullptr, INPUT_PAGE_SIZE, PROT_READ, MAP_SHARED, owned_fd, 0);
  close(owned_fd);
  if (page == MAP_FAILED)
    return false;

  std::lock_guard lock(s_state_mutex);
  if (s_input_page)
    munmap(s_input_page, INPUT_PAGE_SIZE);
  s_input_page = page;
  return true;
}

void ClearInputPage()
{
  std::lock_guard lock(s_state_mutex);
  if (s_input_page)
  {
    munmap(s_input_page, INPUT_PAGE_SIZE);
    s_input_page = nullptr;
  }
}

void SetOverlayButton(u32 button, bool pressed)
{
  if (button >= BUTTON_MASKS.size())
    return;

  std::lock_guard lock(s_state_mutex);
  if (button == 0)
  {
    s_overlay_coin = pressed;
    return;
  }

  if (pressed)
    s_overlay_control |= BUTTON_MASKS[button];
  else
    s_overlay_control &= ~BUTTON_MASKS[button];
}

void SetOverlayAxis(u32 axis, float value, bool active)
{
  if (axis >= s_overlay_axes.size())
    return;

  std::lock_guard lock(s_state_mutex);
  s_overlay_axes[axis] = value;
  s_overlay_axis_active[axis] = active;
}

void ClearOverlayInput()
{
  std::lock_guard lock(s_state_mutex);
  s_overlay_control = 0;
  s_overlay_coin = false;
  s_overlay_axes.fill(0.0f);
  s_overlay_axis_active.fill(false);
}
#endif
}  // namespace TeknoParrotJvsState
