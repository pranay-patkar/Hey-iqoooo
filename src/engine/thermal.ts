import type { DeviceState, RefreshRate, ThermalEvaluation } from './types';

function stepDownRefreshRate(current: RefreshRate): RefreshRate {
  if (current === 144) return 90;
  if (current === 120) return 90;
  if (current === 90) return 60;
  return 60;
}

export function evaluateThermalPolicy(state: DeviceState): ThermalEvaluation {
  const nextState: DeviceState = {
    ...state,
    messages: state.messages.map((m) => ({ ...m })),
  };
  const actionsTaken: string[] = [];

  // Branch 1: Game active AND temp >= 42°C
  if (!state.isGameActive || state.batteryTempC < 42) {
    nextState.bypassCharging = false;
    nextState.backgroundSyncCapped = false;
    nextState.ramTrimmedMb = 0;
    return {
      status: 'nominal',
      actionsTaken: ['Thermals within safe envelope — background telemetry monitoring only'],
      pillAlert: null,
      nextState,
    };
  }

  // Branch 2: Charger plugged in vs unplugged
  if (state.isCharging) {
    nextState.bypassCharging = true;
    nextState.backgroundSyncCapped = true;
    actionsTaken.push('Triggered Bypass Charging (power routed past battery cell)');
    actionsTaken.push('Capped background sync & cloud backups');
  } else {
    nextState.bypassCharging = false;
    nextState.ramTrimmedMb = 840;
    const reducedBrightness = Math.max(25, Math.round(state.brightness * 0.85));
    nextState.brightness = reducedBrightness;
    actionsTaken.push('Trimmed 840 MB of idle background RAM');
    actionsTaken.push(`Reduced display brightness by 15% (now ${reducedBrightness}%)`);
  }

  // Branch 3: Temp still >= 44°C
  if (state.batteryTempC >= 44) {
    const steppedHz = stepDownRefreshRate(state.refreshRate);
    nextState.refreshRate = steppedHz;
    actionsTaken.push(`Stepped display refresh rate from ${state.refreshRate}Hz to ${steppedHz}Hz`);
    const pillAlert = `Thermal Guard (${state.batteryTempC.toFixed(1)}°C): ${
      state.isCharging ? 'Bypass Charging' : 'RAM Trim'
    } + ${steppedHz}Hz active`;
    nextState.lastPillToast = pillAlert;

    return {
      status: 'critical',
      actionsTaken,
      pillAlert,
      nextState,
    };
  }

  const pillAlert = `Thermal Guard (${state.batteryTempC.toFixed(1)}°C): ${
    state.isCharging ? 'Bypass Charging active' : 'RAM trimmed & brightness eased'
  }`;
  nextState.lastPillToast = pillAlert;

  return {
    status: 'mitigating',
    actionsTaken,
    pillAlert,
    nextState,
  };
}
