import React, { useState } from 'react';
import { ArrowRight, Cpu, Layers, Mic, Terminal } from 'lucide-react';
import type { CommandResult, DeviceState, SavedMacro } from '../engine/types';
import { DeviceSimulator } from './DeviceSimulator';

interface AgentWorkspaceProps {
  device: DeviceState;
  history: CommandResult[];
  savedMacros: SavedMacro[];
  onRunCommand: (command: string) => void;
  onToggleShizuku: () => void;
}

const PRESET_COMMANDS = [
  {
    label: 'Monster Mode + DND (<200ms)',
    command: 'Hey iQ, turn on Monster Mode and enable DND',
    category: 'Offline Edge Router',
  },
  {
    label: 'WhatsApp Rahul + DND Chain',
    command:
      "Hey iQ, check my last WhatsApp from Rahul, tell him I'll join in 10 mins, and switch on DND",
    category: 'Hybrid Edge + Cloud',
  },
  {
    label: 'Grab Cab ETA to Squad Chat',
    command: 'Hey iQ, grab my Uber cab ETA and send it to squad chat',
    category: 'Vision Fallback',
  },
  {
    label: 'Toggle Wi-Fi & 45% Brightness',
    command: 'Hey iQ, turn off Wi-Fi and set brightness to 45%',
    category: '3-Tier Permission Waterfall',
  },
];

function routeLabel(route: CommandResult['route']): string {
  switch (route) {
    case 'local_edge':
      return 'Local Edge Fast-Path (Offline)';
    case 'hybrid_chain':
      return 'Hybrid Edge + Cloud Chain';
    case 'cloud_planner':
      return 'Cloud Planner + Accessibility Loop';
  }
}

function layerColorClass(layer: CommandResult['steps'][number]['layer']): string {
  switch (layer) {
    case 'edge':
    case 'hardware':
      return 'text-emerald-400';
    case 'cloud':
      return 'text-amber-400';
    case 'vision':
      return 'text-[#FFD100]';
    case 'accessibility':
      return 'text-sky-400';
  }
}

export const AgentWorkspace: React.FC<AgentWorkspaceProps> = ({
  device,
  history,
  savedMacros,
  onRunCommand,
  onToggleShizuku,
}) => {
  const [input, setInput] = useState('');
  const [validationError, setValidationError] = useState<string | null>(null);
  const [selectedHistoryId, setSelectedHistoryId] = useState<string | null>(null);

  const activeTrace =
    history.find((item) => item.id === selectedHistoryId) ?? history[0] ?? null;

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = input.trim();
    if (!trimmed) {
      setValidationError('Enter a voice or text command to dispatch to the router.');
      return;
    }
    setValidationError(null);
    onRunCommand(trimmed);
    setSelectedHistoryId(null);
    setInput('');
  };

  const handlePresetClick = (command: string) => {
    setValidationError(null);
    onRunCommand(command);
    setSelectedHistoryId(null);
  };

  return (
    <div className="grid grid-cols-1 items-start gap-6 xl:grid-cols-12">
      {/* Left 7 Columns: Command Composer + Live Execution Trace */}
      <div className="flex flex-col gap-6 xl:col-span-7">
        {/* Command Input & Presets */}
        <section
          aria-label="Hey iQ Command Router"
          className="rounded-xl border border-white/10 bg-[#13151A] p-5"
        >
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <div>
              <h2 className="font-display text-lg font-semibold text-[#F4F5F7]">
                Hybrid Edge + Cloud Command Router
              </h2>
              <p className="mt-0.5 text-sm text-[#9CA3AF]">
                Hardware toggles execute offline under 200ms. Multi-step cross-app chains escalate
                automatically without leaving the active game.
              </p>
            </div>
          </div>

          <form onSubmit={handleSubmit} className="mt-4">
            <label htmlFor="hey-iq-command-input" className="sr-only">
              Speak or type a Hey iQ command
            </label>
            <div className="flex flex-col gap-2.5 sm:flex-row">
              <div className="relative flex-1">
                <Mic
                  className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-[#FFD100]"
                  aria-hidden="true"
                />
                <input
                  id="hey-iq-command-input"
                  type="text"
                  value={input}
                  onChange={(e) => {
                    setInput(e.target.value);
                    if (validationError) setValidationError(null);
                  }}
                  placeholder='Try "Hey iQ, turn on Monster Mode" or "Set alarm for 6:30 AM"'
                  className="w-full rounded-lg border border-white/12 bg-[#0B0C0E] py-2.5 pr-3.5 pl-10 text-sm text-[#F4F5F7] placeholder:text-[#6B7280] focus:border-[#FFD100] focus:outline-none"
                />
              </div>
              <button
                type="submit"
                className="inline-flex shrink-0 items-center justify-center gap-2 whitespace-nowrap rounded-lg bg-[#FFD100] px-5 py-2.5 text-sm font-semibold text-[#0B0C0E] transition-colors hover:bg-[#FFE047] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FFD100]"
              >
                Run Command
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>
            {validationError && (
              <p role="alert" className="mt-2 text-xs text-red-400">
                {validationError}
              </p>
            )}
          </form>

          {/* Preset Scenarios */}
          <div className="mt-5 border-t border-white/8 pt-4">
            <p className="mb-2.5 text-xs font-medium text-[#9CA3AF]">
              Test scenarios from architecture spec
            </p>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {PRESET_COMMANDS.map((preset) => (
                <button
                  key={preset.label}
                  type="button"
                  onClick={() => handlePresetClick(preset.command)}
                  className="flex flex-col items-start rounded-lg border border-white/10 bg-[#181B22] px-3.5 py-2.5 text-left transition-colors hover:border-[#FFD100]/50 hover:bg-[#1E222B] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FFD100]"
                >
                  <span className="text-xs font-semibold text-[#F4F5F7]">{preset.label}</span>
                  <span className="mt-0.5 text-[11px] text-[#9CA3AF]">{preset.category}</span>
                </button>
              ))}
            </div>

            {savedMacros.length > 0 && (
              <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1.5 text-xs text-[#9CA3AF]">
                <span>Saved voice triggers:</span>
                {savedMacros.map((macro) => (
                  <button
                    key={macro.id}
                    type="button"
                    onClick={() => handlePresetClick(macro.voiceTrigger)}
                    className="font-medium text-[#FFD100] underline-offset-4 hover:underline"
                  >
                    "{macro.voiceTrigger}"
                  </button>
                ))}
              </div>
            )}
          </div>
        </section>

        {/* Live Execution Trace & Accessibility XML Inspector */}
        <section
          aria-label="Execution Trace Inspector"
          className="rounded-xl border border-white/10 bg-[#13151A] p-5"
        >
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/8 pb-3">
            <div className="flex items-center gap-2">
              <Cpu className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
              <h2 className="font-display text-base font-semibold text-[#F4F5F7]">
                Live Execution Pipeline
              </h2>
            </div>
            {activeTrace && (
              <div className="flex items-center gap-2 font-mono text-xs tabular-nums text-[#9CA3AF]">
                <span className={activeTrace.offlineCapable ? 'text-emerald-400' : 'text-amber-400'}>
                  {routeLabel(activeTrace.route)}
                </span>
                <span aria-hidden="true">·</span>
                <span data-testid="trace-latency" className="font-semibold text-[#F4F5F7]">
                  {activeTrace.totalLatencyMs}ms
                </span>
              </div>
            )}
          </div>

          {!activeTrace ? (
            <div className="py-10 text-center">
              <Layers className="mx-auto h-7 w-7 text-[#6B7280]" aria-hidden="true" />
              <p className="mt-3 text-sm font-medium text-[#D1D5DB]">
                No command dispatched yet
              </p>
              <p className="mt-1 text-xs text-[#9CA3AF]">
                Run a hardware toggle or multi-step voice command above to inspect local routing,
                Shizuku tiers, and AccessibilityNodeInfo XML calls.
              </p>
            </div>
          ) : (
            <div className="mt-4">
              <div className="mb-4 flex flex-wrap items-baseline justify-between gap-2 text-xs">
                <p className="font-medium text-[#F4F5F7]">
                  Command: <span className="text-[#FFD100]">"{activeTrace.command}"</span>
                </p>
                <p className="font-mono tabular-nums text-[#9CA3AF]">
                  Pill Output: {activeTrace.pillSummary}
                </p>
              </div>

              <ol className="divide-y divide-white/8">
                {activeTrace.steps.map((step, index) => (
                  <li key={step.id} className="py-3 first:pt-0 last:pb-0">
                    <div className="flex items-baseline justify-between gap-3">
                      <div className="flex items-baseline gap-2.5">
                        <span className="font-mono text-xs tabular-nums text-[#6B7280]">
                          0{index + 1}
                        </span>
                        <span className="text-sm font-semibold text-[#F4F5F7]">{step.stage}</span>
                        <span
                          className={`font-mono text-[11px] uppercase ${layerColorClass(step.layer)}`}
                        >
                          {step.layer}
                        </span>
                      </div>
                      <span className="shrink-0 font-mono text-xs tabular-nums text-[#9CA3AF]">
                        +{step.latencyMs}ms
                      </span>
                    </div>
                    <p className="mt-1 pl-6 text-xs leading-relaxed text-[#9CA3AF]">
                      {step.detail}
                    </p>
                    {step.xmlNode && (
                      <div className="mt-2 ml-6 flex items-start gap-2 rounded-md border border-white/8 bg-[#0B0C0E] px-3 py-2 font-mono text-[11px] text-[#D1D5DB]">
                        <Terminal
                          className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[#FFD100]"
                          aria-hidden="true"
                        />
                        <code className="break-all">{step.xmlNode}</code>
                      </div>
                    )}
                  </li>
                ))}
              </ol>

              {/* Recent Dispatch History */}
              {history.length > 1 && (
                <div className="mt-5 border-t border-white/8 pt-4">
                  <p className="mb-2 text-xs font-medium text-[#9CA3AF]">Recent runs</p>
                  <div className="flex flex-col divide-y divide-white/6">
                    {history.slice(0, 5).map((item) => {
                      const isSelected = item.id === activeTrace.id;
                      return (
                        <button
                          key={item.id}
                          type="button"
                          onClick={() => setSelectedHistoryId(item.id)}
                          className={`flex items-center justify-between gap-4 py-2 text-left text-xs transition-colors ${
                            isSelected
                              ? 'text-[#FFD100]'
                              : 'text-[#9CA3AF] hover:text-[#F4F5F7]'
                          }`}
                        >
                          <span className="truncate font-medium">{item.command}</span>
                          <span className="shrink-0 font-mono tabular-nums">
                            {item.totalLatencyMs}ms · {item.timestamp}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}
            </div>
          )}
        </section>
      </div>

      {/* Right 5 Columns: Live iQOO Device Preview */}
      <div className="xl:col-span-5">
        <DeviceSimulator
          device={device}
          onQuickCommand={handlePresetClick}
          onToggleShizuku={onToggleShizuku}
        />
      </div>
    </div>
  );
};
