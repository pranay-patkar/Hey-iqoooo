import React, { useState } from 'react';
import {
  BellOff,
  Flame,
  Gauge,
  MessageSquare,
  PlugZap,
  ShieldCheck,
  Sun,
  Wifi,
  WifiOff,
  Zap,
} from 'lucide-react';
import type { DeviceState } from '../engine/types';

interface DeviceSimulatorProps {
  device: DeviceState;
  onQuickCommand: (command: string) => void;
  onToggleShizuku: () => void;
}

export const DeviceSimulator: React.FC<DeviceSimulatorProps> = ({
  device,
  onQuickCommand,
  onToggleShizuku,
}) => {
  const [pillExpanded, setPillExpanded] = useState(false);

  const screenDimOpacity = Math.max(0.05, Math.min(0.68, (100 - device.brightness) / 135));
  const tempSeverity =
    device.batteryTempC >= 44
      ? 'text-red-400'
      : device.batteryTempC >= 42
        ? 'text-amber-400'
        : 'text-emerald-400';

  return (
    <section
      aria-label="iQOO Live Device Preview"
      className="flex flex-col gap-5 rounded-xl border border-white/10 bg-[#13151A] p-5"
    >
      <div className="flex items-center justify-between gap-4 border-b border-white/8 pb-3">
        <div>
          <h2 className="font-display text-base font-semibold text-[#F4F5F7]">
            Live iQOO Device Canvas
          </h2>
          <p className="text-xs text-[#9CA3AF]">
            Origin Island floating overlay · Zero game interruption
          </p>
        </div>
        <button
          type="button"
          onClick={onToggleShizuku}
          className="shrink-0 whitespace-nowrap rounded-lg border border-white/12 bg-[#1A1D24] px-3 py-1.5 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FFD100]"
        >
          Shizuku: {device.shizukuAuthorized ? 'Authorized' : 'Disabled'}
        </button>
      </div>

      {/* Simulated Phone Hardware Frame */}
      <div className="mx-auto w-full max-w-[360px] rounded-[28px] border border-white/15 bg-[#090A0C] p-3">
        <div
          className="relative overflow-hidden rounded-[20px] border border-white/10 bg-[#0F131A]"
          style={{ minHeight: '420px' }}
        >
          {/* Active Fullscreen Game Surface */}
          <div className="relative flex h-[420px] flex-col justify-between p-4">
            {/* Subtle tactical game background pattern (pure CSS/SVG, no flicker) */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 opacity-35"
              style={{
                backgroundImage:
                  'radial-gradient(circle at 50% 42%, rgba(255, 209, 0, 0.14) 0%, rgba(15, 19, 26, 0) 58%), linear-gradient(rgba(255,255,255,0.03) 1px, transparent 1px), linear-gradient(90deg, rgba(255,255,255,0.03) 1px, transparent 1px)',
                backgroundSize: '100% 100%, 28px 28px, 28px 28px',
              }}
            />

            {/* Brightness simulation scrim */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 bg-black transition-opacity duration-200"
              style={{ opacity: screenDimOpacity }}
            />

            {/* Top Android Status Bar */}
            <div className="relative z-10 flex items-center justify-between text-[11px] font-mono tabular-nums text-[#D1D5DB]">
              <span>10:54</span>
              <div className="flex items-center gap-2.5">
                {device.dndEnabled && (
                  <span className="inline-flex items-center gap-1 text-[#FFD100]">
                    <BellOff className="h-3 w-3" aria-hidden="true" />
                    DND
                  </span>
                )}
                <span className="inline-flex items-center gap-1">
                  {device.wifiEnabled ? (
                    <Wifi className="h-3 w-3 text-[#F4F5F7]" aria-hidden="true" />
                  ) : (
                    <WifiOff className="h-3 w-3 text-[#9CA3AF]" aria-hidden="true" />
                  )}
                </span>
                <span>{device.batteryPercent}%</span>
              </div>
            </div>

            {/* Origin Island Floating Pill Overlay */}
            <div className="relative z-20 mt-2">
              <button
                type="button"
                aria-expanded={pillExpanded}
                onClick={() => setPillExpanded((prev) => !prev)}
                className="w-full rounded-2xl border border-[#FFD100]/70 bg-[#0B0C0E]/95 px-3.5 py-2.5 text-left transition-colors hover:border-[#FFD100] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FFD100]"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-display text-xs font-semibold tracking-wide text-[#FFD100]">
                    Hey iQ Overlay
                  </span>
                  <span className="font-mono text-[11px] tabular-nums text-[#9CA3AF]">
                    {pillExpanded ? 'Close controls' : 'Quick actions'}
                  </span>
                </div>
                <p
                  data-testid="pill-toast"
                  className="mt-1 truncate text-xs font-medium text-[#F4F5F7]"
                >
                  {device.lastPillToast}
                </p>
              </button>

              {pillExpanded && (
                <div className="mt-2 grid grid-cols-2 gap-1.5 rounded-xl border border-white/12 bg-[#0E1014]/95 p-2">
                  <button
                    type="button"
                    onClick={() =>
                      onQuickCommand(
                        device.monsterMode
                          ? 'Turn off Monster Mode'
                          : 'Turn on Monster Mode'
                      )
                    }
                    className="whitespace-nowrap rounded-lg border border-white/10 bg-[#171A21] px-2.5 py-2 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100]"
                  >
                    Monster: {device.monsterMode ? 'ON' : 'OFF'}
                  </button>
                  <button
                    type="button"
                    onClick={() =>
                      onQuickCommand(device.dndEnabled ? 'Disable DND' : 'Enable DND')
                    }
                    className="whitespace-nowrap rounded-lg border border-white/10 bg-[#171A21] px-2.5 py-2 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100]"
                  >
                    DND: {device.dndEnabled ? 'ON' : 'OFF'}
                  </button>
                  <button
                    type="button"
                    onClick={() =>
                      onQuickCommand(device.wifiEnabled ? 'Turn off Wi-Fi' : 'Turn on Wi-Fi')
                    }
                    className="whitespace-nowrap rounded-lg border border-white/10 bg-[#171A21] px-2.5 py-2 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100]"
                  >
                    Wi-Fi: {device.wifiEnabled ? 'ON' : 'OFF'}
                  </button>
                  <button
                    type="button"
                    onClick={() => onQuickCommand('Activate bypass charging')}
                    className="whitespace-nowrap rounded-lg border border-white/10 bg-[#171A21] px-2.5 py-2 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100]"
                  >
                    Bypass Charge
                  </button>
                </div>
              )}
            </div>

            {/* Full-Screen Game Centerpiece */}
            <div className="relative z-10 my-auto flex flex-col items-center justify-center py-6 text-center">
              <div className="flex h-28 w-28 items-center justify-center rounded-full border border-white/12 bg-[#121721]/70">
                <div className="flex h-16 w-16 items-center justify-center rounded-full border border-[#FFD100]/35">
                  <div className="h-1.5 w-1.5 rounded-full bg-[#FFD100]" />
                </div>
              </div>
              <p className="mt-4 font-display text-sm font-semibold text-[#F4F5F7]">
                {device.foregroundApp}
              </p>
              <p className="mt-1 font-mono text-xs tabular-nums text-[#9CA3AF]">
                {device.refreshRate} FPS locked · Focus preserved
              </p>
            </div>

            {/* Bottom In-Game Telemetry Bar */}
            <div className="relative z-10 flex items-center justify-between border-t border-white/10 pt-2.5 font-mono text-[11px] tabular-nums text-[#D1D5DB]">
              <span>{device.monsterMode ? 'MONSTER GOVERNOR' : 'BALANCED MODE'}</span>
              <span className={tempSeverity}>{device.batteryTempC.toFixed(1)}°C</span>
            </div>
          </div>
        </div>
      </div>

      {/* Hardware Telemetry Readout Grid */}
      <dl className="grid grid-cols-2 gap-x-4 gap-y-3 border-t border-white/8 pt-4 text-xs">
        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <Zap className="h-3.5 w-3.5 text-[#FFD100]" aria-hidden="true" />
            Monster Mode
          </dt>
          <dd
            data-testid="state-monster"
            className={`font-mono font-medium ${device.monsterMode ? 'text-[#FFD100]' : 'text-[#D1D5DB]'}`}
          >
            {device.monsterMode ? 'ON' : 'OFF'}
          </dd>
        </div>

        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <BellOff className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Do Not Disturb
          </dt>
          <dd
            data-testid="state-dnd"
            className={`font-mono font-medium ${device.dndEnabled ? 'text-[#FFD100]' : 'text-[#D1D5DB]'}`}
          >
            {device.dndEnabled ? 'ON' : 'OFF'}
          </dd>
        </div>

        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <Gauge className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Refresh Rate
          </dt>
          <dd data-testid="state-hz" className="font-mono font-medium tabular-nums text-[#F4F5F7]">
            {device.refreshRate}Hz
          </dd>
        </div>

        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <Sun className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Brightness
          </dt>
          <dd
            data-testid="state-brightness"
            className="font-mono font-medium tabular-nums text-[#F4F5F7]"
          >
            {device.brightness}%
          </dd>
        </div>

        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <PlugZap className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Bypass Charge
          </dt>
          <dd
            data-testid="state-bypass"
            className={`font-mono font-medium ${device.bypassCharging ? 'text-emerald-400' : 'text-[#D1D5DB]'}`}
          >
            {device.bypassCharging ? 'ACTIVE' : 'STANDBY'}
          </dd>
        </div>

        <div className="flex items-center justify-between">
          <dt className="inline-flex items-center gap-1.5 text-[#9CA3AF]">
            <Flame className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Battery Temp
          </dt>
          <dd className={`font-mono font-medium tabular-nums ${tempSeverity}`}>
            {device.batteryTempC.toFixed(1)}°C
          </dd>
        </div>
      </dl>

      {/* Background Notifications / Inline Replies */}
      <div className="border-t border-white/8 pt-4">
        <div className="mb-2.5 flex items-center justify-between">
          <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#D1D5DB]">
            <MessageSquare className="h-3.5 w-3.5 text-[#9CA3AF]" aria-hidden="true" />
            Background App Inbox
          </h3>
          <span className="text-[11px] text-[#9CA3AF]">
            {device.alarmTime ? `Alarm · ${device.alarmTime}` : 'Accessibility listener ready'}
          </span>
        </div>
        <ul className="divide-y divide-white/8 text-xs">
          {device.messages.slice(0, 3).map((msg) => (
            <li key={msg.id} className="py-2">
              <div className="flex items-center justify-between gap-2 text-[#9CA3AF]">
                <span className="font-medium text-[#F4F5F7]">
                  {msg.sender} · {msg.app}
                </span>
                <span className="font-mono text-[11px] tabular-nums">{msg.timestamp}</span>
              </div>
              <p className="mt-0.5 text-[#9CA3AF]">{msg.text}</p>
              {msg.reply && (
                <p
                  data-testid={`reply-${msg.id}`}
                  className="mt-1 inline-flex items-center gap-1.5 text-emerald-400"
                >
                  <ShieldCheck className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                  Replied inline: "{msg.reply}"
                </p>
              )}
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
};
