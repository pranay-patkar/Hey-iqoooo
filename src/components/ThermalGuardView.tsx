import React from 'react';
import { Flame, Gauge, PlugZap, ShieldAlert, Trash2 } from 'lucide-react';
import type { DeviceState, ThermalEvaluation, ThermalEvent } from '../engine/types';

interface ThermalGuardViewProps {
  device: DeviceState;
  evaluation: ThermalEvaluation;
  events: ThermalEvent[];
  onUpdateThermalInputs: (updates: Partial<Pick<DeviceState, 'batteryTempC' | 'isCharging' | 'isGameActive'>>) => void;
  onClearEvents: () => void;
}

export const ThermalGuardView: React.FC<ThermalGuardViewProps> = ({
  device,
  evaluation,
  events,
  onUpdateThermalInputs,
  onClearEvents,
}) => {
  const statusStyles =
    evaluation.status === 'critical'
      ? { text: 'text-red-400', label: 'Critical Throttle Guard Active (44°C+)' }
      : evaluation.status === 'mitigating'
        ? { text: 'text-amber-400', label: 'Proactive Mitigation Active (42°C+)' }
        : { text: 'text-emerald-400', label: 'Nominal Thermal Envelope (<42°C)' };

  const branchGameAnd42 = device.isGameActive && device.batteryTempC >= 42;
  const branchCharging = branchGameAnd42 && device.isCharging;
  const branchBattery = branchGameAnd42 && !device.isCharging;
  const branchCritical44 = branchGameAnd42 && device.batteryTempC >= 44;

  return (
    <div className="flex flex-col gap-6">
      {/* Top Grid: Interactive Telemetry Simulator + Active Policy Summary */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <section
          aria-label="Thermal Telemetry Controls"
          className="rounded-xl border border-white/10 bg-[#13151A] p-5 lg:col-span-7"
        >
          <div className="flex flex-wrap items-baseline justify-between gap-2 border-b border-white/8 pb-3">
            <div>
              <h2 className="font-display text-lg font-semibold text-[#F4F5F7]">
                Proactive Thermal & Gaming Guard
              </h2>
              <p className="mt-0.5 text-sm text-[#9CA3AF]">
                Adjust battery temperature, charging state, and foreground game activity to test
                automated reflex actions before frame drops happen.
              </p>
            </div>
          </div>

          <div className="mt-5 space-y-5">
            {/* Temperature Slider */}
            <div>
              <div className="flex items-center justify-between text-sm">
                <label htmlFor="battery-temp-slider" className="font-medium text-[#F4F5F7]">
                  Battery Sensor Temperature
                </label>
                <span
                  data-testid="thermal-temp-readout"
                  className={`font-mono text-base font-semibold tabular-nums ${statusStyles.text}`}
                >
                  {device.batteryTempC.toFixed(1)}°C
                </span>
              </div>
              <input
                id="battery-temp-slider"
                type="range"
                min={34}
                max={47}
                step={0.5}
                value={device.batteryTempC}
                onChange={(e) =>
                  onUpdateThermalInputs({ batteryTempC: parseFloat(e.target.value) })
                }
                className="mt-2.5 h-2 w-full cursor-pointer appearance-none rounded-lg bg-[#242833] accent-[#FFD100]"
              />
              <div className="mt-2 flex flex-wrap gap-2">
                {[
                  { label: '38.0°C Safe', value: 38 },
                  { label: 'Simulate 43°C Alert', value: 43 },
                  { label: '45.0°C Critical', value: 45 },
                ].map((preset) => (
                  <button
                    key={preset.label}
                    type="button"
                    onClick={() => onUpdateThermalInputs({ batteryTempC: preset.value })}
                    className={`whitespace-nowrap rounded-md border px-3 py-1.5 font-mono text-xs tabular-nums transition-colors ${
                      device.batteryTempC === preset.value
                        ? 'border-[#FFD100] bg-[#FFD100] font-semibold text-[#0B0C0E]'
                        : 'border-white/12 bg-[#1A1D24] text-[#D1D5DB] hover:border-white/30'
                    }`}
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
            </div>

            {/* Hardware State Toggles */}
            <div className="grid grid-cols-1 gap-3 border-t border-white/8 pt-4 sm:grid-cols-2">
              <button
                type="button"
                aria-pressed={device.isCharging}
                onClick={() => onUpdateThermalInputs({ isCharging: !device.isCharging })}
                className={`flex items-center justify-between rounded-lg border px-4 py-3 text-left transition-colors ${
                  device.isCharging
                    ? 'border-[#FFD100]/70 bg-[#1B1D14] text-[#F4F5F7]'
                    : 'border-white/10 bg-[#181B22] text-[#9CA3AF] hover:text-[#F4F5F7]'
                }`}
              >
                <span className="inline-flex items-center gap-2 text-sm font-medium">
                  <PlugZap className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
                  Charger Plugged In
                </span>
                <span className="font-mono text-xs font-semibold">
                  {device.isCharging ? 'YES' : 'NO'}
                </span>
              </button>

              <button
                type="button"
                aria-pressed={device.isGameActive}
                onClick={() => onUpdateThermalInputs({ isGameActive: !device.isGameActive })}
                className={`flex items-center justify-between rounded-lg border px-4 py-3 text-left transition-colors ${
                  device.isGameActive
                    ? 'border-[#FFD100]/70 bg-[#1B1D14] text-[#F4F5F7]'
                    : 'border-white/10 bg-[#181B22] text-[#9CA3AF] hover:text-[#F4F5F7]'
                }`}
              >
                <span className="inline-flex items-center gap-2 text-sm font-medium">
                  <Gauge className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
                  Game Active (Foreground)
                </span>
                <span className="font-mono text-xs font-semibold">
                  {device.isGameActive ? 'YES' : 'NO'}
                </span>
              </button>
            </div>
          </div>
        </section>

        {/* Right: Real-Time Reflex Outcome */}
        <section
          aria-label="Active Thermal Reflex Outcome"
          className="rounded-xl border border-white/10 bg-[#13151A] p-5 lg:col-span-5"
        >
          <div className="flex items-center gap-2 border-b border-white/8 pb-3">
            <ShieldAlert className={`h-4 w-4 ${statusStyles.text}`} aria-hidden="true" />
            <h2 className="font-display text-base font-semibold text-[#F4F5F7]">
              Current Policy Response
            </h2>
          </div>

          <p data-testid="thermal-status" className={`mt-4 text-sm font-semibold ${statusStyles.text}`}>
            {statusStyles.label}
          </p>

          <ul className="mt-3 space-y-2 text-xs text-[#D1D5DB]">
            {evaluation.actionsTaken.map((action, idx) => (
              <li key={idx} className="flex items-start gap-2">
                <span className="font-mono text-[#FFD100]">0{idx + 1}.</span>
                <span>{action}</span>
              </li>
            ))}
          </ul>

          <dl className="mt-5 grid grid-cols-2 gap-3 border-t border-white/8 pt-4 font-mono text-xs tabular-nums">
            <div>
              <dt className="text-[#9CA3AF]">Bypass Charging</dt>
              <dd data-testid="thermal-bypass" className="mt-0.5 text-sm font-semibold text-[#F4F5F7]">
                {device.bypassCharging ? 'ACTIVE' : 'OFF'}
              </dd>
            </div>
            <div>
              <dt className="text-[#9CA3AF]">Refresh Rate</dt>
              <dd data-testid="thermal-hz" className="mt-0.5 text-sm font-semibold text-[#F4F5F7]">
                {device.refreshRate}Hz
              </dd>
            </div>
            <div>
              <dt className="text-[#9CA3AF]">Display Brightness</dt>
              <dd className="mt-0.5 text-sm font-semibold text-[#F4F5F7]">{device.brightness}%</dd>
            </div>
            <div>
              <dt className="text-[#9CA3AF]">Background RAM Freed</dt>
              <dd className="mt-0.5 text-sm font-semibold text-[#F4F5F7]">
                {device.ramTrimmedMb} MB
              </dd>
            </div>
          </dl>
        </section>
      </div>

      {/* Decision Flowchart Matrix */}
      <section
        aria-label="Thermal Decision Pipeline"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5"
      >
        <div className="mb-4 flex items-center gap-2">
          <Flame className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
          <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
            Live Thermal Decision Path
          </h3>
        </div>
        <div className="grid grid-cols-1 gap-3 md:grid-cols-4">
          <div
            className={`rounded-lg border p-3.5 text-xs ${
              branchGameAnd42
                ? 'border-[#FFD100] bg-[#1C1B12] text-[#F4F5F7]'
                : 'border-white/10 bg-[#171A21] text-[#9CA3AF]'
            }`}
          >
            <p className="font-mono text-[11px] text-[#FFD100]">Stage 1 · Threshold</p>
            <p className="mt-1 font-semibold text-[#F4F5F7]">Game Active & Temp ≥ 42°C</p>
            <p className="mt-1">
              {branchGameAnd42 ? 'Triggered — evaluating power path' : 'Idle — continuous watch'}
            </p>
          </div>

          <div
            className={`rounded-lg border p-3.5 text-xs ${
              branchCharging
                ? 'border-[#FFD100] bg-[#1C1B12] text-[#F4F5F7]'
                : 'border-white/10 bg-[#171A21] text-[#9CA3AF]'
            }`}
          >
            <p className="font-mono text-[11px] text-[#FFD100]">Stage 2A · Plugged In</p>
            <p className="mt-1 font-semibold text-[#F4F5F7]">Bypass Charging + Cap Sync</p>
            <p className="mt-1">Stops battery cell heating while gaming on AC power.</p>
          </div>

          <div
            className={`rounded-lg border p-3.5 text-xs ${
              branchBattery
                ? 'border-[#FFD100] bg-[#1C1B12] text-[#F4F5F7]'
                : 'border-white/10 bg-[#171A21] text-[#9CA3AF]'
            }`}
          >
            <p className="font-mono text-[11px] text-[#FFD100]">Stage 2B · On Battery</p>
            <p className="mt-1 font-semibold text-[#F4F5F7]">Trim RAM & Drop Brightness 15%</p>
            <p className="mt-1">Releases background hogs and lowers OLED thermal output.</p>
          </div>

          <div
            className={`rounded-lg border p-3.5 text-xs ${
              branchCritical44
                ? 'border-red-400 bg-[#231517] text-[#F4F5F7]'
                : 'border-white/10 bg-[#171A21] text-[#9CA3AF]'
            }`}
          >
            <p className="font-mono text-[11px] text-red-400">Stage 3 · ≥ 44°C</p>
            <p className="mt-1 font-semibold text-[#F4F5F7]">Step Refresh Rate + Pill Alert</p>
            <p className="mt-1">Drops refresh rate smoothly and alerts via floating pill.</p>
          </div>
        </div>
      </section>

      {/* Thermal Event Log Table */}
      <section
        aria-label="Thermal Telemetry Event Log"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5"
      >
        <div className="mb-3 flex items-center justify-between gap-4">
          <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
            Recorded Thermal Events
          </h3>
          {events.length > 0 && (
            <button
              type="button"
              onClick={onClearEvents}
              className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-md border border-white/10 px-2.5 py-1.5 text-xs text-[#9CA3AF] transition-colors hover:border-white/25 hover:text-[#F4F5F7]"
            >
              <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
              Clear Log
            </button>
          )}
        </div>

        {events.length === 0 ? (
          <div className="py-8 text-center text-xs text-[#9CA3AF]">
            No thermal mitigation events logged yet. Push battery temperature to 42°C or higher to
            observe automated intervention.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-white/10 text-[#9CA3AF]">
                  <th className="py-2.5 pr-4 font-medium">Time</th>
                  <th className="py-2.5 pr-4 font-medium">Status</th>
                  <th className="py-2.5 pr-4 font-medium">Action Executed</th>
                  <th className="py-2.5 pr-4 text-right font-medium">Temp</th>
                  <th className="py-2.5 text-right font-medium">Refresh Rate</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-white/6">
                {events.map((ev) => (
                  <tr key={ev.id} className="hover:bg-white/[0.02]">
                    <td className="py-2.5 pr-4 font-mono tabular-nums text-[#9CA3AF]">
                      {ev.timestamp}
                    </td>
                    <td
                      className={`py-2.5 pr-4 font-medium ${
                        ev.status === 'critical'
                          ? 'text-red-400'
                          : ev.status === 'mitigating'
                            ? 'text-amber-400'
                            : 'text-emerald-400'
                      }`}
                    >
                      {ev.status === 'critical'
                        ? 'Critical'
                        : ev.status === 'mitigating'
                          ? 'Mitigating'
                          : 'Nominal'}
                    </td>
                    <td className="py-2.5 pr-4 text-[#D1D5DB]">{ev.actionsTaken.join(' · ')}</td>
                    <td className="py-2.5 pr-4 text-right font-mono tabular-nums text-[#F4F5F7]">
                      {ev.tempC.toFixed(1)}°C
                    </td>
                    <td className="py-2.5 text-right font-mono tabular-nums text-[#F4F5F7]">
                      {ev.refreshRateAfter}Hz
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
};
