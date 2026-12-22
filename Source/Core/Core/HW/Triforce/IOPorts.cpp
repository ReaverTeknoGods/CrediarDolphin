// Copyright 2026 Dolphin Emulator Project
// SPDX-License-Identifier: GPL-2.0-or-later

#include "Core/HW/Triforce/IOPorts.h"

#include <algorithm>
#include <cstring>

#include <fmt/ranges.h>

#include "Common/Assert.h"
#include "Common/BitUtils.h"
#include "Common/ChunkFile.h"

#include "Core/HW/DVD/AMMediaboard.h"
#include "Core/HW/GCPad.h"
#include "Core/HW/SI/SI.h"
#include "Core/HW/SI/SI_Device.h"
#include "Core/HW/TeknoParrotJvsState.h"
#include "Core/HW/Triforce/FZeroAX.h"
#include "Core/HW/Triforce/ICCardReader.h"
#include "Core/System.h"

#include "InputCommon/GCPadStatus.h"
#include "VideoCommon/OnScreenDisplay.h"

namespace Triforce
{

namespace
{
struct TeknoParrotPlayerInput
{
  bool start;
  bool service;
  bool button1;
  bool button2;
  bool button3;
  bool left;
  bool up;
  bool right;
  bool down;
  bool button4;
  bool button5;
  bool button6;
  bool button7;
  bool button8;
  bool button9;
};

TeknoParrotPlayerInput GetTeknoParrotPlayerInput(u32 control, std::size_t player)
{
  constexpr std::array<u32, 2> START{0x00000002, 0x00000008};
  constexpr std::array<u32, 2> SERVICE{0x00000040, 0x00000100};
  constexpr std::array<u32, 2> BUTTON1{0x00000004, 0x00000010};
  constexpr std::array<u32, 2> BUTTON2{0x00000020, 0x00000080};
  constexpr std::array<u32, 2> BUTTON3{0x00000200, 0x00004000};
  constexpr std::array<u32, 2> LEFT{0x00000400, 0x00008000};
  constexpr std::array<u32, 2> UP{0x00000800, 0x00010000};
  constexpr std::array<u32, 2> RIGHT{0x00001000, 0x00020000};
  constexpr std::array<u32, 2> DOWN{0x00002000, 0x00040000};
  constexpr std::array<u32, 2> BUTTON4{0x00080000, 0x00800000};
  constexpr std::array<u32, 2> BUTTON5{0x00100000, 0x01000000};
  constexpr std::array<u32, 2> BUTTON6{0x00200000, 0x02000000};
  constexpr std::array<u32, 2> BUTTON7{0x00400000, 0x04000000};
  constexpr std::array<u32, 2> BUTTON8{0x08000000, 0x20000000};
  constexpr std::array<u32, 2> BUTTON9{0x10000000, 0x40000000};

  return {
      .start = (control & START[player]) != 0,
      .service = (control & SERVICE[player]) != 0,
      .button1 = (control & BUTTON1[player]) != 0,
      .button2 = (control & BUTTON2[player]) != 0,
      .button3 = (control & BUTTON3[player]) != 0,
      .left = (control & LEFT[player]) != 0,
      .up = (control & UP[player]) != 0,
      .right = (control & RIGHT[player]) != 0,
      .down = (control & DOWN[player]) != 0,
      .button4 = (control & BUTTON4[player]) != 0,
      .button5 = (control & BUTTON5[player]) != 0,
      .button6 = (control & BUTTON6[player]) != 0,
      .button7 = (control & BUTTON7[player]) != 0,
      .button8 = (control & BUTTON8[player]) != 0,
      .button9 = (control & BUTTON9[player]) != 0,
  };
}

u16 ExpandTeknoParrotAnalog(u8 value)
{
  return Common::ExpandValue<u16>(value, 8);
}
}  // namespace

void IOPorts::Update()
{
  m_system_inputs = 0x00;
  m_switch_inputs.fill(0x00);
  m_analog_inputs.fill(NEUTRAL_ANALOG_VALUE);
  m_coin_inputs.fill(false);

  std::ranges::for_each(m_io_adapters, &IOAdapter::Update);
}

std::span<u8> IOPorts::GetSwitchInputs(u32 player_index)
{
  ASSERT(player_index < PLAYER_COUNT);

  return std::span{m_switch_inputs}.subspan(SWITCH_INPUT_BYTES_PER_PLAYER * player_index,
                                            SWITCH_INPUT_BYTES_PER_PLAYER);
}

std::span<const u8> IOPorts::GetSwitchInputs(u32 player_index) const
{
  ASSERT(player_index < PLAYER_COUNT);

  return std::span{m_switch_inputs}.subspan(SWITCH_INPUT_BYTES_PER_PLAYER * player_index,
                                            SWITCH_INPUT_BYTES_PER_PLAYER);
}

void IOPorts::DoState(PointerWrap& p)
{
  p.Do(m_status_switches);

  // Input states need not be state saved. They are updated before use.

  p.Do(m_generic_outputs);

  for (auto& io_adapter : m_io_adapters)
    io_adapter->DoState(p);
}

void IOPorts::AddIOAdapter(std::unique_ptr<IOAdapter> adapter)
{
  adapter->SetIOPorts(this);
  m_io_adapters.emplace_back(std::move(adapter));
}

IOAdapter::IOAdapter() = default;
IOAdapter::~IOAdapter() = default;

void IOPorts::SetGenericOutputs(std::span<const u8> bytes)
{
  if (bytes.size() > m_generic_outputs.size())
  {
    WARN_LOG_FMT(SERIALINTERFACE_JVSIO, "SetGenericOutputs: Unexpected byte count: {}",
                 bytes.size());
  }

  const auto bytes_to_copy = std::min(bytes.size(), GENERIC_OUTPUT_BYTE_COUNT);

  const bool no_change = std::ranges::equal(bytes.first(bytes_to_copy),
                                            std::span{m_generic_outputs}.first(bytes_to_copy));
  if (no_change)
    return;

  decltype(m_generic_outputs) bits_set{};
  decltype(m_generic_outputs) bits_cleared{};

  for (std::size_t i = 0; i != bytes_to_copy; ++i)
  {
    bits_set[i] = u8(~m_generic_outputs[i]) & bytes[i];
    bits_cleared[i] = m_generic_outputs[i] & u8(~bytes[i]);

    m_generic_outputs[i] = bytes[i];
  }

  DEBUG_LOG_FMT(SERIALINTERFACE_JVSIO, "SetGenericOutputs: set:{:02x} clr:{:02x} ({:02x})",
                fmt::join(bits_set, " "), fmt::join(bits_cleared, " "),
                fmt::join(m_generic_outputs, " "));

  for (auto& adapter : m_io_adapters)
  {
    adapter->HandleGenericOutputsChanged(bits_set, bits_cleared);
  }
}

void IOPorts::ResetGenericOutputs()
{
  SetGenericOutputs(std::array<u8, GENERIC_OUTPUT_BYTE_COUNT>{});
}

void IOAdapter::Update()
{
}

void IOAdapter::DoState(PointerWrap& p)
{
}

void IOAdapter::HandleGenericOutputsChanged(std::span<const u8> bits_set,
                                            std::span<const u8> bits_cleared)
{
}

void Common_IOAdapter::Update()
{
  auto* const io_ports = GetIOPorts();
  const auto coin_inputs = io_ports->GetCoinInputs();

  // Test/Service input is also possible this way, but we handle them via JVS IO instead.
  // const auto status_switches = io_ports->GetStatusSwitches();
  // status_switches[0] &= ~0x80; // Test
  // status_switches[0] &= ~0x40; // Service

  for (int i = 0; i != IOPorts::PLAYER_COUNT; ++i)
  {
    if (m_system.GetSerialInterface().GetDeviceType(i) != SerialInterface::SIDEVICE_AM_BASEBOARD)
      continue;

    const GCPadStatus pad_status = Pad::GetStatus(i);

    // Test button
    if (pad_status.switches & SWITCH_TEST)
    {
      if (AMMediaboard::GetTestMenu())
      {
        *io_ports->GetSystemInputs() |= 0x80u;
      }
      else
      {
        // Trying to access the test menu without SegaBoot present will cause a crash.
        OSD::AddMessage("Test menu is disabled due to missing SegaBoot.", OSD::Duration::NORMAL,
                        OSD::Color::RED);
      }
    }

    const auto switch_inputs = io_ports->GetSwitchInputs(i);

    // Service button
    if (pad_status.switches & SWITCH_SERVICE)
      switch_inputs[0] |= 0x40;

    // Coin button
    if (pad_status.switches & SWITCH_COIN)
      coin_inputs[i] = true;
  }
}

void TeknoParrot_IOAdapter::ApplyStrikerInputs(IOPorts& ports,
                                               const TeknoParrotJvsState::Snapshot& snapshot,
                                               bool allow_test)
{
  u32 control = 0;
  u32 coin = 0;
  std::memcpy(&control, snapshot.data() + 8, sizeof(control));
  std::memcpy(&coin, snapshot.data() + 32, sizeof(coin));

  // The native adapters have already polled Dolphin's pad. With TPUI attached a single key
  // must not also trigger the pad's default Start, Shoot or Pass binding.
  *ports.GetSystemInputs() = allow_test && (control & 1) ? 0x80 : 0;
  ports.GetCoinInputs()[0] = coin != 0;
  ports.GetCoinInputs()[1] = false;

  const auto analog_inputs = ports.GetAnalogInputs();
  for (u32 player = 0; player != IOPorts::PLAYER_COUNT; ++player)
  {
    const auto input = GetTeknoParrotPlayerInput(control, player);
    const auto switches = ports.GetSwitchInputs(player);
    switches[0] &= 0x10;  // Preserve the card presence sensor.
    switches[1] &= 0x20;  // Preserve the card eject sensor.
    if (input.start)
      switches[0] |= 0x80;
    if (input.service)
      switches[0] |= 0x40;
    if (input.button1)
      switches[0] |= 0x01;
    if (input.button2)
      switches[0] |= 0x02;
    if (input.button3)
      switches[1] |= 0x80;
    if (input.button9)
      switches[1] |= 0x40;
    if (input.button4)
      switches[0] |= 0x20;
    if (input.button5)
      switches[0] |= 0x08;
    if (input.button6)
      switches[0] |= 0x04;

    // A newly allocated or unbound player has two zero bytes. VS4 reserves the Y endpoints
    // during calibration, so a valid full-left/full-down input is still distinguishable.
    const auto axis = player * 2;
    const u8 x = snapshot[12 + axis];
    const u8 y = snapshot[13 + axis];
    const bool unbound = x == 0 && y == 0;
    analog_inputs[axis] = ExpandTeknoParrotAnalog(unbound ? 0x7f : u8(0xff - y));
    analog_inputs[axis + 1] = ExpandTeknoParrotAnalog(unbound ? 0x80 : x);
  }
}

void TeknoParrot_IOAdapter::Update()
{
  TeknoParrotJvsState::Snapshot snapshot;
  if (!TeknoParrotJvsState::ReadSnapshot(&snapshot))
    return;

  const auto game_type = AMMediaboard::GetGameType();
  if (game_type == AMMediaboard::VirtuaStriker4 || game_type == AMMediaboard::VirtuaStriker4_2006)
  {
    ApplyStrikerInputs(*GetIOPorts(), snapshot, AMMediaboard::GetTestMenu());
    return;
  }

  u32 control = 0;
  u32 coin = 0;
  std::memcpy(&control, snapshot.data() + 8, sizeof(control));
  std::memcpy(&coin, snapshot.data() + 32, sizeof(coin));

  auto* const io_ports = GetIOPorts();
  if ((control & 0x00000001) != 0 && AMMediaboard::GetTestMenu())
    *io_ports->GetSystemInputs() |= 0x80;

  std::array<TeknoParrotPlayerInput, IOPorts::PLAYER_COUNT> players{
      GetTeknoParrotPlayerInput(control, 0), GetTeknoParrotPlayerInput(control, 1)};

  for (std::size_t player = 0; player != players.size(); ++player)
  {
    if (players[player].service)
      io_ports->GetSwitchInputs(static_cast<u32>(player))[0] |= 0x40;
  }

  io_ports->GetCoinInputs()[0] = coin != 0;

  const auto analog_inputs = io_ports->GetAnalogInputs();

  using namespace AMMediaboard;
  switch (game_type)
  {
  case FZeroAX:
  case FZeroAXMonster:
  {
    const auto& p1 = players[0];
    const auto p1_switches = io_ports->GetSwitchInputs(0);
    const auto p2_switches = io_ports->GetSwitchInputs(1);

    if (p1.start)
      p1_switches[0] |= 0x80;
    if (p1.button1)
      p1_switches[0] |= 0x02;  // Boost
    if (p1.button4)
      p1_switches[0] |= 0x20;
    if (p1.button5)
      p1_switches[0] |= 0x10;
    if (p1.button6)
      p1_switches[0] |= 0x08;
    if (p1.button7)
      p1_switches[0] |= 0x04;
    if (p1.button8)
      p2_switches[0] |= 0x20;  // Paddle left
    if (p1.button2)
      p2_switches[0] |= 0x10;  // Paddle right

    // Preserve the native motor initialization's servo-position override.
    if (!m_fzero_steering_wheel || !m_fzero_steering_wheel->IsInitializing())
      analog_inputs[0] = ExpandTeknoParrotAnalog(snapshot[12]);
    analog_inputs[1] = ExpandTeknoParrotAnalog(snapshot[13]);
    analog_inputs[4] = ExpandTeknoParrotAnalog(snapshot[14]);
    analog_inputs[5] = ExpandTeknoParrotAnalog(snapshot[15]);
    break;
  }
  case MarioKartGP:
  case MarioKartGP2:
  {
    const auto& p1 = players[0];
    const auto switches = io_ports->GetSwitchInputs(0);
    if (p1.start)
      switches[0] |= 0x80;
    if (p1.button1)
      switches[1] |= 0x20;  // Item
    if (p1.button2)
      switches[1] |= 0x02;  // VS-Cancel

    analog_inputs[0] = ExpandTeknoParrotAnalog(snapshot[12]);
    analog_inputs[1] = ExpandTeknoParrotAnalog(snapshot[14]);
    analog_inputs[2] = ExpandTeknoParrotAnalog(snapshot[15]);
    break;
  }
  case VirtuaStriker3:
  {
    for (std::size_t player = 0; player != players.size(); ++player)
    {
      const auto& input = players[player];
      const auto switches = io_ports->GetSwitchInputs(static_cast<u32>(player));
      if (input.start)
        switches[0] |= 0x80;
      if (input.up)
        switches[0] |= 0x20;
      if (input.down)
        switches[0] |= 0x10;
      if (input.left)
        switches[0] |= 0x08;
      if (input.right)
        switches[0] |= 0x04;
      if (input.button1)
        switches[0] |= 0x01;
      if (input.button2)
        switches[1] |= 0x80;
      if (input.button3)
        switches[0] |= 0x02;
    }
    break;
  }
  case GekitouProYakyuu:
  {
    for (std::size_t player = 0; player != players.size(); ++player)
    {
      const auto& input = players[player];
      const auto switches = io_ports->GetSwitchInputs(static_cast<u32>(player));
      if (input.start)
        switches[0] |= 0x80;
      if (input.up)
        switches[0] |= 0x20;
      if (input.down)
        switches[0] |= 0x10;
      if (input.left)
        switches[0] |= 0x08;
      if (input.right)
        switches[0] |= 0x04;
      if (input.button1)
        switches[0] |= 0x01;
      if (input.button2)
        switches[0] |= 0x02;
      if (input.button3)
        switches[1] |= 0x80;
    }
    break;
  }
  case KeyOfAvalon:
  {
    const auto& p1 = players[0];
    const auto switches = io_ports->GetSwitchInputs(0);
    if (p1.start)
      switches[0] |= 0x80;
    if (p1.button1)
      switches[0] |= 0x04;
    if (p1.button2)
      switches[0] |= 0x08;
    break;
  }
  default:
    break;
  }
}

void VirtuaStriker3_IOAdapter::Update()
{
  auto* const io_ports = GetIOPorts();

  for (int i = 0; i != IOPorts::PLAYER_COUNT; ++i)
  {
    const auto switch_inputs = io_ports->GetSwitchInputs(i);
    const GCPadStatus pad_status = Pad::GetStatus(i);

    // Start
    if (pad_status.button & PAD_BUTTON_START)
      switch_inputs[0] |= 0x80;
    // Up
    if (pad_status.button & PAD_BUTTON_UP)
      switch_inputs[0] |= 0x20;
    // Down
    if (pad_status.button & PAD_BUTTON_DOWN)
      switch_inputs[0] |= 0x10;
    // Left
    if (pad_status.button & PAD_BUTTON_LEFT)
      switch_inputs[0] |= 0x08;
    // Right
    if (pad_status.button & PAD_BUTTON_RIGHT)
      switch_inputs[0] |= 0x04;
    // Long Pass
    if (pad_status.button & PAD_BUTTON_X)
      switch_inputs[0] |= 0x02;
    // Shoot
    if (pad_status.button & PAD_BUTTON_B)
      switch_inputs[0] |= 0x01;

    // Short Pass
    if (pad_status.button & PAD_BUTTON_A)
      switch_inputs[1] |= 0x80;
  }
}

void VirtuaStriker4Common_IOAdapter::Update()
{
  auto* const io_ports = GetIOPorts();
  const auto generic_outputs = io_ports->GetGenericOutputs();

  const bool is_slot_a_locked = generic_outputs[0] & SLOT_A_LOCK_BIT;
  const bool is_slot_b_locked = generic_outputs[0] & SLOT_B_LOCK_BIT;

  // FYI: VS4 and VS4_2006 won't accept cards when both are presented at the same time.
  // It expects to load and lock one before the second is inserted.

  if (is_slot_a_locked)
  {
    // If slot A is locked, insert slot B.
    if (m_card_readers[1]->IsReadyToInsertCard())
      m_card_readers[1]->InsertCard();
  }
  else
  {
    // If slot A is unlocked, remove slot B if unlocked.
    if (m_card_readers[1]->IsCardPresent() && !is_slot_b_locked)
      m_card_readers[1]->EjectCard();
  }

  // Insert slot A.
  if (m_card_readers[0]->IsReadyToInsertCard())
    m_card_readers[0]->InsertCard();

  const auto analog_inputs = io_ports->GetAnalogInputs();

  for (int i = 0; i != IOPorts::PLAYER_COUNT; ++i)
  {
    const auto switch_inputs = io_ports->GetSwitchInputs(i);

    // Bit 0x10 of each player's 1st byte is a card presence switch.
    Common::SetBit(switch_inputs[0], 4, m_card_readers[i]->IsCardPresent());

    // Bit 0x20 of each player's 2nd byte is some kind of "eject" sensor.
    Common::SetBit(switch_inputs[1], 5, m_card_readers[i]->IsEjecting());

    const GCPadStatus pad_status = Pad::GetStatus(i);

    // Start
    if (pad_status.button & PAD_BUTTON_START)
      switch_inputs[0] |= 0x80;
    // Tactics (U)
    if (pad_status.button & PAD_BUTTON_LEFT)
      switch_inputs[0] |= 0x20;
    // Tactics (M)
    if (pad_status.button & PAD_BUTTON_UP)
      switch_inputs[0] |= 0x08;
    // Tactics (D)
    if (pad_status.button & PAD_BUTTON_RIGHT)
      switch_inputs[0] |= 0x04;
    // Short Pass
    if (pad_status.button & PAD_BUTTON_A)
      switch_inputs[0] |= 0x02;
    // Long Pass
    if (pad_status.button & PAD_BUTTON_X)
      switch_inputs[0] |= 0x01;

    // Shoot
    if (pad_status.button & PAD_BUTTON_B)
      switch_inputs[1] |= 0x80;
    // Dash
    if (pad_status.button & PAD_BUTTON_Y)
      switch_inputs[1] |= 0x40;

    // Movement
    analog_inputs[(2 * i) + 0] = Common::ExpandValue<u16>(0xff - pad_status.stickY, 8);
    analog_inputs[(2 * i) + 1] = Common::ExpandValue<u16>(pad_status.stickX, 8);
  }
}

void VirtuaStriker4Common_IOAdapter::HandleGenericOutputsChanged(std::span<const u8> bits_set,
                                                                 std::span<const u8> bits_cleared)
{
  const u8 bits_changed_0 = bits_set[0] | bits_cleared[0];

  if (bits_changed_0 & SLOT_A_LOCK_BIT)
  {
    INFO_LOG_FMT(SERIALINTERFACE_JVSIO, "JVS-IO: Slot 1: {}",
                 (bits_set[0] & SLOT_A_LOCK_BIT) ? "Locked" : "Unlocked");
  }

  if (bits_changed_0 & SLOT_B_LOCK_BIT)
  {
    INFO_LOG_FMT(SERIALINTERFACE_JVSIO, "JVS-IO: Slot 2: {}",
                 (bits_set[0] & SLOT_B_LOCK_BIT) ? "Locked" : "Unlocked");
  }
}

void VirtuaStriker4_2006_IOAdapter::HandleGenericOutputsChanged(std::span<const u8> bits_set,
                                                                std::span<const u8> bits_cleared)
{
  (void)bits_cleared;

  // Unlike VirtuaStriker4, which uses ICCardCommand::Eject,
  //  VirtuaStriker4_2006 triggers card ejection with JVS-IO.

  if (bits_set[0] & SLOT_A_EJECT_BIT)
    m_card_readers[0]->EjectCard();

  if (bits_set[0] & SLOT_B_EJECT_BIT)
    m_card_readers[1]->EjectCard();
}

void GekitouProYakyuu_IOAdapter::Update()
{
  auto* const io_ports = GetIOPorts();

  for (int i = 0; i != IOPorts::PLAYER_COUNT; ++i)
  {
    // Gekitou isn't as picky as VS4. We can insert cards whenever.
    if (m_card_readers[i]->IsReadyToInsertCard())
      m_card_readers[i]->InsertCard();

    const auto switch_inputs = io_ports->GetSwitchInputs(i);

    // Bit 0x40 of each player's 2nd byte is a card presence switch.
    Common::SetBit(switch_inputs[1], 6, m_card_readers[i]->IsCardPresent());

    const GCPadStatus pad_status = Pad::GetStatus(i);

    // Start
    if (pad_status.button & PAD_BUTTON_START)
      switch_inputs[0] |= 0x80;
    // Up
    if (pad_status.button & PAD_BUTTON_UP)
      switch_inputs[0] |= 0x20;
    // Down
    if (pad_status.button & PAD_BUTTON_DOWN)
      switch_inputs[0] |= 0x10;
    // Left
    if (pad_status.button & PAD_BUTTON_LEFT)
      switch_inputs[0] |= 0x08;
    // Right
    if (pad_status.button & PAD_BUTTON_RIGHT)
      switch_inputs[0] |= 0x04;
    // B
    if (pad_status.button & PAD_BUTTON_A)
      switch_inputs[0] |= 0x02;
    // A
    if (pad_status.button & PAD_BUTTON_B)
      switch_inputs[0] |= 0x01;

    // Gekitou
    if (pad_status.button & PAD_TRIGGER_L)
      switch_inputs[1] |= 0x80;
  }
}

void GekitouProYakyuu_IOAdapter::HandleGenericOutputsChanged(std::span<const u8> bits_set,
                                                             std::span<const u8> bits_cleared)
{
  (void)bits_set;

  // When a card is inserted Gekitou sets the relevant "lock" bit.
  // When done with the card it clears this bit, then expects the card presence to be cleared.
  // I guess we need to treat this as an alternative to ICCardCommand::Eject.

  if (bits_cleared[0] & SLOT_A_LOCK_BIT)
    m_card_readers[0]->EjectCard();

  if (bits_cleared[0] & SLOT_B_LOCK_BIT)
    m_card_readers[1]->EjectCard();
}

void KeyOfAvalon_IOAdapter::Update()
{
  // Note that the game sometimes does a few InsertCheck when it still wants a card.
  constexpr u8 insert_check_count_before_removing_card = 10;

  if (m_card_reader->GetCardPresentInsertCheckCount() >= insert_check_count_before_removing_card)
    m_card_reader->EjectCard();

  if (m_card_reader->IsReadyToInsertCard())
    m_card_reader->InsertCard();

  const auto switch_inputs = GetIOPorts()->GetSwitchInputs(0);
  const GCPadStatus pad_status = Pad::GetStatus(0);

  // Debug On
  if (pad_status.button & PAD_BUTTON_START)
    switch_inputs[0] |= 0x80;
  // Switch 2
  if (pad_status.button & PAD_BUTTON_B)
    switch_inputs[0] |= 0x08;
  // Switch 1
  if (pad_status.button & PAD_BUTTON_A)
    switch_inputs[0] |= 0x04;
}

}  // namespace Triforce
