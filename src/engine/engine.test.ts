import test from 'node:test';
import assert from 'node:assert/strict';
import {
  createInitialDeviceState,
  resolveExecutionTier,
  routeCommand,
} from './router';
import { evaluateThermalPolicy } from './thermal';
import {
  compileMacroSteps,
  createSeedMacros,
  RECORDABLE_ACTION_PALETTE,
  simulateMacroReplay,
} from './macros';

test('local hardware commands route offline under 200ms', () => {
  const initial = createInitialDeviceState();
  const result = routeCommand('Hey iQ, turn on Monster Mode and enable DND', initial);

  assert.equal(result.route, 'local_edge');
  assert.equal(result.offlineCapable, true);
  assert.ok(result.totalLatencyMs < 200, `Expected <200ms, got ${result.totalLatencyMs}ms`);
  assert.equal(result.nextState.monsterMode, true);
  assert.equal(result.nextState.dndEnabled, true);
});

test('3-tier execution waterfall falls back from Shizuku to Accessibility Quick-Settings', () => {
  assert.equal(resolveExecutionTier('dnd', false), 'tier1_standard_api');
  assert.equal(resolveExecutionTier('wifi', true), 'tier2_shizuku_binder');
  assert.equal(resolveExecutionTier('wifi', false), 'tier3_accessibility_tap');

  const noShizuku = { ...createInitialDeviceState(), shizukuAuthorized: false };
  const result = routeCommand('Turn off Wi-Fi', noShizuku);
  assert.equal(result.nextState.wifiEnabled, false);
  assert.ok(result.steps.some((s) => s.tier === 'tier3_accessibility_tap'));
});

test('hybrid in-game WhatsApp + DND chain executes local DND and cloud WhatsApp reply', () => {
  const initial = createInitialDeviceState();
  const result = routeCommand(
    "Hey iQ, check my last WhatsApp from Rahul, tell him I'll join in 10 mins, and switch on DND",
    initial
  );

  assert.equal(result.route, 'hybrid_chain');
  assert.equal(result.offlineCapable, false);
  assert.equal(result.nextState.dndEnabled, true);
  const rahul = result.nextState.messages.find((m) => m.sender === 'Rahul');
  assert.equal(rahul?.reply, "I'll join in 10 mins");
});

test('proactive thermal guard enforces charging bypass and 44C refresh rate step-down', () => {
  const safe = evaluateThermalPolicy({ ...createInitialDeviceState(), batteryTempC: 38.5 });
  assert.equal(safe.status, 'nominal');
  assert.equal(safe.nextState.bypassCharging, false);

  const warmCharging = evaluateThermalPolicy({
    ...createInitialDeviceState(),
    batteryTempC: 42.5,
    isCharging: true,
    isGameActive: true,
  });
  assert.equal(warmCharging.status, 'mitigating');
  assert.equal(warmCharging.nextState.bypassCharging, true);
  assert.equal(warmCharging.nextState.backgroundSyncCapped, true);

  const hotUnplugged = evaluateThermalPolicy({
    ...createInitialDeviceState(),
    batteryTempC: 44.6,
    isCharging: false,
    isGameActive: true,
    brightness: 80,
    refreshRate: 144,
  });
  assert.equal(hotUnplugged.status, 'critical');
  assert.equal(hotUnplugged.nextState.ramTrimmedMb, 840);
  assert.equal(hotUnplugged.nextState.brightness, 68);
  assert.equal(hotUnplugged.nextState.refreshRate, 90);
});

test('macro compiler strips coordinates and replay engine self-heals on UI change', () => {
  const compiled = compileMacroSteps(RECORDABLE_ACTION_PALETTE.slice(0, 3));
  assert.equal(compiled.length, 3);
  assert.ok(compiled.every((step) => step.coordsStripped));

  const [seed] = createSeedMacros();
  const fastReplay = simulateMacroReplay(seed, false);
  assert.equal(fastReplay.usedCloudVision, false);
  assert.equal(fastReplay.updatedMacro.runCount, seed.runCount + 1);
  assert.equal(fastReplay.updatedMacro.healedCount, seed.healedCount);

  const healedReplay = simulateMacroReplay(seed, true);
  assert.equal(healedReplay.usedCloudVision, true);
  assert.equal(healedReplay.updatedMacro.healedCount, seed.healedCount + 1);
  assert.ok(healedReplay.updatedMacro.steps[1].selector.endsWith('_healed'));
});
