// Copyright 2026 Nico Giansanti
// SPDX-License-Identifier: GPL-2.0-or-later

#include <gtest/gtest.h>

#include <cstring>
#include <string>

#ifdef _WIN32
#include <windows.h>
#elif defined(ANDROID)
#include <cstdlib>
#include <unistd.h>
#endif

#include "Core/HW/TeknoParrotJvsState.h"
#include "Core/HW/Triforce/IOPorts.h"

namespace
{
using namespace Triforce;
using TeknoParrotJvsState::Snapshot;

Snapshot MakeSnapshot(u32 buttons = 0, u32 coin = 0)
{
  Snapshot snapshot{};
  std::memcpy(snapshot.data() + 8, &buttons, sizeof(buttons));
  std::memcpy(snapshot.data() + 32, &coin, sizeof(coin));
  snapshot[12] = snapshot[13] = snapshot[14] = snapshot[15] = 0x80;
  return snapshot;
}

TEST(TeknoParrotStriker, IdleLauncherReplacesNativeButtonsButKeepsCardSensors)
{
  IOPorts ports;
  *ports.GetSystemInputs() = 0x80;
  for (u32 i = 0; i < IOPorts::PLAYER_COUNT; ++i)
  {
    ports.GetCoinInputs()[i] = true;
    ports.GetSwitchInputs(i)[0] = 0xff;
    ports.GetSwitchInputs(i)[1] = 0xff;
  }

  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, MakeSnapshot(), true);
  EXPECT_EQ(*ports.GetSystemInputs(), 0);
  for (u32 i = 0; i < IOPorts::PLAYER_COUNT; ++i)
  {
    EXPECT_FALSE(ports.GetCoinInputs()[i]);
    EXPECT_EQ(ports.GetSwitchInputs(i)[0], 0x10);
    EXPECT_EQ(ports.GetSwitchInputs(i)[1], 0x20);
  }
}

TEST(TeknoParrotStriker, ButtonsAreIndependentAndReleaseImmediately)
{
  struct Button
  {
    u32 p1;
    u32 p2;
    u8 first;
    u8 second;
  };
  constexpr Button buttons[] = {
      {0x00000002, 0x00000008, 0x80, 0}, {0x00000040, 0x00000100, 0x40, 0},
      {0x00000004, 0x00000010, 0x01, 0}, {0x00000020, 0x00000080, 0x02, 0},
      {0x00000200, 0x00004000, 0, 0x80}, {0x10000000, 0x40000000, 0, 0x40},
      {0x00080000, 0x00800000, 0x20, 0}, {0x00100000, 0x01000000, 0x08, 0},
      {0x00200000, 0x02000000, 0x04, 0},
  };

  IOPorts ports;
  for (const auto button : buttons)
  {
    for (u32 player = 0; player < IOPorts::PLAYER_COUNT; ++player)
    {
      const auto pressed = MakeSnapshot(player == 0 ? button.p1 : button.p2);
      TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, pressed, true);
      EXPECT_EQ(ports.GetSwitchInputs(player)[0], button.first);
      EXPECT_EQ(ports.GetSwitchInputs(player)[1], button.second);
      EXPECT_EQ(ports.GetSwitchInputs(1 - player)[0], 0);
      EXPECT_EQ(ports.GetSwitchInputs(1 - player)[1], 0);
      TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, MakeSnapshot(), true);
      EXPECT_EQ(ports.GetSwitchInputs(player)[0], 0);
      EXPECT_EQ(ports.GetSwitchInputs(player)[1], 0);
    }
  }

  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, MakeSnapshot(1, 1), false);
  EXPECT_TRUE(ports.GetCoinInputs()[0]);
  EXPECT_FALSE(ports.GetCoinInputs()[1]);
  EXPECT_EQ(*ports.GetSystemInputs(), 0);
  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, MakeSnapshot(1), true);
  EXPECT_FALSE(ports.GetCoinInputs()[0]);
  EXPECT_EQ(*ports.GetSystemInputs(), 0x80);
}

TEST(TeknoParrotStriker, UnboundPlayersAreCenteredAndCornersStillWork)
{
  IOPorts ports;
  Snapshot snapshot{};
  const auto axes = ports.GetAnalogInputs();
  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, snapshot, false);
  EXPECT_EQ(axes[0], 0x7fff);
  EXPECT_EQ(axes[1], 0x8000);
  EXPECT_EQ(axes[2], 0x7fff);
  EXPECT_EQ(axes[3], 0x8000);
  snapshot[13] = 1;
  snapshot[14] = 255;
  snapshot[15] = 254;
  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, snapshot, false);
  EXPECT_EQ(axes[0], 0xfe00);
  EXPECT_EQ(axes[1], 0);
  EXPECT_EQ(axes[2], 0x01ff);
  EXPECT_EQ(axes[3], 0xffff);
}

#ifdef _WIN32
TEST(TeknoParrotStriker, ReaderDoesNotHoldLauncherButtonsAfterDisconnect)
{
  const std::string name = "Dolphin_Test_JVS_" + std::to_string(GetCurrentProcessId());
  Snapshot snapshot{};
  EXPECT_FALSE(TeknoParrotJvsState::ReadWindowsSnapshot(&snapshot, name.c_str()));

  const auto publish = [&](const Snapshot& state) {
    const HANDLE file = CreateFileMappingA(INVALID_HANDLE_VALUE, nullptr, PAGE_READWRITE, 0,
                                           static_cast<DWORD>(state.size()), name.c_str());
    ASSERT_NE(file, nullptr);
    void* const view = MapViewOfFile(file, FILE_MAP_WRITE, 0, 0, state.size());
    if (view)
    {
      std::memcpy(view, state.data(), state.size());
      EXPECT_TRUE(TeknoParrotJvsState::ReadWindowsSnapshot(&snapshot, name.c_str()));
      EXPECT_EQ(snapshot, state);
      UnmapViewOfFile(view);
    }
    CloseHandle(file);
    ASSERT_NE(view, nullptr);
  };
  publish(MakeSnapshot(0x206, 1));
  EXPECT_FALSE(TeknoParrotJvsState::ReadWindowsSnapshot(&snapshot, name.c_str()));
  EXPECT_EQ(snapshot, Snapshot{});
  publish(MakeSnapshot());
}
#elif defined(ANDROID)
TEST(TeknoParrotStriker, OverlayReleaseReturnsToMappedPlayerInputs)
{
  using namespace TeknoParrotJvsState;
  std::string name = testing::TempDir() + "Dolphin_Test_JVS_XXXXXX";
  const int fd = mkstemp(name.data());
  ASSERT_GE(fd, 0);
  unlink(name.c_str());
  const Snapshot mapped = MakeSnapshot(8);
  const bool attached = ftruncate(fd, 4096) == 0 &&
                        write(fd, mapped.data(), mapped.size()) == static_cast<ssize_t>(mapped.size()) &&
                        SetInputPageFileDescriptor(fd);
  close(fd);
  ASSERT_TRUE(attached);

  Snapshot snapshot{};
  IOPorts ports;
  SetOverlayButton(1, true);  // P1 Start
  SetOverlayButton(8, true);  // P1 Shoot
  EXPECT_TRUE(ReadSnapshot(&snapshot));
  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, snapshot, false);
  EXPECT_EQ(ports.GetSwitchInputs(0)[0], 0x80);
  EXPECT_EQ(ports.GetSwitchInputs(0)[1], 0x80);
  EXPECT_EQ(ports.GetSwitchInputs(1)[0], 0x80);

  ClearOverlayInput();
  EXPECT_TRUE(ReadSnapshot(&snapshot));
  EXPECT_EQ(snapshot, mapped);
  TeknoParrot_IOAdapter::ApplyStrikerInputs(ports, snapshot, false);
  EXPECT_EQ(ports.GetSwitchInputs(0)[0], 0);
  EXPECT_EQ(ports.GetSwitchInputs(0)[1], 0);
  EXPECT_EQ(ports.GetSwitchInputs(1)[0], 0x80);
  ClearInputPage();
  EXPECT_FALSE(ReadSnapshot(&snapshot));
}
#endif
}  // namespace
