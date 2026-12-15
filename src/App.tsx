import React, { useEffect, useState } from 'react';
import {
  Cpu,
  Flame,
  Layers,
  Menu,
  RotateCcw,
  Workflow,
  X,
} from 'lucide-react';
import { createInitialDeviceState, routeCommand } from './engine/router';
import { evaluateThermalPolicy } from './engine/thermal';
import { createSeedMacros } from './engine/macros';
import type {
  CommandResult,
  DeviceState,
  SavedMacro,
  ThermalEvent,
} from './engine/types';
import { AgentWorkspace } from './components/AgentWorkspace';
import { ThermalGuardView } from './components/ThermalGuardView';
import { MacroStudioView } from './components/MacroStudioView';
import { ArchitectureView } from './components/ArchitectureView';

type ActiveTab = 'simulator' | 'thermal' | 'macros' | 'architecture';

const MACROS_STORAGE_KEY = 'hey-iq-saved-macros-v1';

const NAV_ITEMS: { id: ActiveTab; label: string; icon: React.ComponentType<{ className?: string }> }[] = [
  { id: 'simulator', label: 'Agent Simulator', icon: Cpu },
  { id: 'thermal', label: 'Thermal Guard', icon: Flame },
  { id: 'macros', label: 'Macro Studio', icon: Workflow },
  { id: 'architecture', label: 'Architecture', icon: Layers },
];

function loadInitialMacros(): SavedMacro[] {
  try {
    const raw = window.localStorage.getItem(MACROS_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as SavedMacro[];
      if (Array.isArray(parsed) && parsed.length > 0) {
        return parsed;
      }
    }
  } catch {
    // Fallback to seed macros if storage is unavailable
  }
  return createSeedMacros();
}

export function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('simulator');
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [device, setDevice] = useState<DeviceState>(() => createInitialDeviceState());
  const [history, setHistory] = useState<CommandResult[]>([]);
  const [thermalEvents, setThermalEvents] = useState<ThermalEvent[]>([]);
  const [macros, setMacros] = useState<SavedMacro[]>(loadInitialMacros);

  useEffect(() => {
    try {
      window.localStorage.setItem(MACROS_STORAGE_KEY, JSON.stringify(macros));
    } catch {
      // Ignore storage quota errors
    }
  }, [macros]);

  const currentThermalEval = evaluateThermalPolicy(device);

  const handleRunCommand = (command: string) => {
    const result = routeCommand(command, device, macros);
    setDevice(result.nextState);
    setHistory((prev) => [result, ...prev]);
  };

  const handleToggleShizuku = () => {
    setDevice((prev) => ({
      ...prev,
      shizukuAuthorized: !prev.shizukuAuthorized,
      lastPillToast: !prev.shizukuAuthorized
        ? 'Shizuku Tier 2 authorized · Silent binder active'
        : 'Shizuku disabled · Falling back to Tier 3 Accessibility',
    }));
  };

  const handleUpdateThermalInputs = (
    updates: Partial<Pick<DeviceState, 'batteryTempC' | 'isCharging' | 'isGameActive'>>
  ) => {
    setDevice((prev) => {
      const candidate: DeviceState = { ...prev, ...updates };
      const evaluation = evaluateThermalPolicy(candidate);
      if (evaluation.status !== 'nominal') {
        const newEvent: ThermalEvent = {
          id: `th-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
          timestamp: new Date().toLocaleTimeString([], {
            hour: '2-digit',
            minute: '2-digit',
            second: '2-digit',
          }),
          tempC: candidate.batteryTempC,
          charging: candidate.isCharging,
          status: evaluation.status,
          actionsTaken: evaluation.actionsTaken,
          refreshRateAfter: evaluation.nextState.refreshRate,
        };
        setThermalEvents((existing) => [newEvent, ...existing].slice(0, 12));
      }
      return evaluation.nextState;
    });
  };

  const handleResetDevice = () => {
    setDevice(createInitialDeviceState());
    setHistory([]);
    setThermalEvents([]);
  };

  const handleSaveMacro = (macro: SavedMacro) => {
    setMacros((prev) => [macro, ...prev]);
  };

  const handleUpdateMacro = (updated: SavedMacro) => {
    setMacros((prev) => prev.map((m) => (m.id === updated.id ? updated : m)));
  };

  const handleDeleteMacro = (macroId: string) => {
    setMacros((prev) => prev.filter((m) => m.id !== macroId));
  };

  const activeNavLabel = NAV_ITEMS.find((item) => item.id === activeTab)?.label ?? 'Agent Simulator';

  return (
    <div className="flex min-h-screen bg-[#0B0C0E] text-[#F4F5F7]">
      {/* Desktop Sidebar */}
      <aside className="hidden w-[248px] shrink-0 flex-col border-r border-white/8 bg-[#0E1014] md:flex">
        <div className="flex h-16 items-center border-b border-white/8 px-5">
          <span className="font-display text-lg font-bold tracking-tight text-[#FFD100]">
            HEY iQ
          </span>
        </div>

        <nav aria-label="Primary Navigation" className="flex-1 space-y-1 p-3">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const isActive = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                aria-current={isActive ? 'page' : undefined}
                onClick={() => setActiveTab(item.id)}
                className={`flex w-full items-center gap-3 whitespace-nowrap rounded-lg px-3.5 py-2.5 text-sm font-medium transition-colors ${
                  isActive
                    ? 'bg-[#FFD100] font-semibold text-[#0B0C0E]'
                    : 'text-[#9CA3AF] hover:bg-white/[0.04] hover:text-[#F4F5F7]'
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                {item.label}
              </button>
            );
          })}
        </nav>

        <div className="border-t border-white/8 px-5 py-4 text-xs text-[#6B7280]">
          <p className="font-medium text-[#9CA3AF]">iQOO Builder Cup</p>
          <p className="mt-0.5">On-Device OS Agent Workbench</p>
        </div>
      </aside>

      {/* Mobile Drawer */}
      {mobileNavOpen && (
        <div className="fixed inset-0 z-50 flex md:hidden">
          <div
            className="fixed inset-0 bg-black/70"
            onClick={() => setMobileNavOpen(false)}
            aria-hidden="true"
          />
          <aside className="relative z-10 flex w-64 flex-col border-r border-white/10 bg-[#0E1014]">
            <div className="flex h-16 items-center justify-between border-b border-white/8 px-5">
              <span className="font-display text-lg font-bold text-[#FFD100]">HEY iQ</span>
              <button
                type="button"
                aria-label="Close navigation menu"
                onClick={() => setMobileNavOpen(false)}
                className="rounded-md p-1.5 text-[#9CA3AF] hover:text-[#F4F5F7]"
              >
                <X className="h-5 w-5" />
              </button>
            </div>
            <nav aria-label="Mobile Navigation" className="space-y-1 p-3">
              {NAV_ITEMS.map((item) => {
                const Icon = item.icon;
                const isActive = activeTab === item.id;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => {
                      setActiveTab(item.id);
                      setMobileNavOpen(false);
                    }}
                    className={`flex w-full items-center gap-3 whitespace-nowrap rounded-lg px-3.5 py-2.5 text-sm font-medium ${
                      isActive
                        ? 'bg-[#FFD100] font-semibold text-[#0B0C0E]'
                        : 'text-[#9CA3AF] hover:bg-white/[0.04] hover:text-[#F4F5F7]'
                    }`}
                  >
                    <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                    {item.label}
                  </button>
                );
              })}
            </nav>
          </aside>
        </div>
      )}

      {/* Main Content Shell */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Top Bar Contract: Breadcrumb Left — Primary Action Right */}
        <header className="flex h-16 items-center justify-between gap-4 border-b border-white/8 bg-[#0E1014] px-4 sm:px-6">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              aria-label="Open navigation menu"
              onClick={() => setMobileNavOpen(true)}
              className="rounded-md p-2 text-[#9CA3AF] hover:text-[#F4F5F7] md:hidden"
            >
              <Menu className="h-5 w-5" />
            </button>
            <div className="flex items-center gap-2 truncate text-sm">
              <span className="font-display font-semibold text-[#9CA3AF]">Hey iQ</span>
              <span aria-hidden="true" className="text-[#4B5563]">
                /
              </span>
              <h1 className="truncate font-display font-semibold text-[#F4F5F7]">
                {activeNavLabel}
              </h1>
            </div>
          </div>

          <button
            type="button"
            onClick={handleResetDevice}
            className="inline-flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-lg border border-white/12 bg-[#161920] px-3.5 py-2 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FFD100]"
          >
            <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
            Reset Device
          </button>
        </header>

        <main className="mx-auto w-full max-w-[1280px] flex-1 p-4 sm:p-6">
          {activeTab === 'simulator' && (
            <AgentWorkspace
              device={device}
              history={history}
              savedMacros={macros}
              onRunCommand={handleRunCommand}
              onToggleShizuku={handleToggleShizuku}
            />
          )}

          {activeTab === 'thermal' && (
            <ThermalGuardView
              device={device}
              evaluation={currentThermalEval}
              events={thermalEvents}
              onUpdateThermalInputs={handleUpdateThermalInputs}
              onClearEvents={() => setThermalEvents([])}
            />
          )}

          {activeTab === 'macros' && (
            <MacroStudioView
              macros={macros}
              onSaveMacro={handleSaveMacro}
              onUpdateMacro={handleUpdateMacro}
              onDeleteMacro={handleDeleteMacro}
            />
          )}

          {activeTab === 'architecture' && (
            <ArchitectureView
              shizukuAuthorized={device.shizukuAuthorized}
              onToggleShizuku={handleToggleShizuku}
            />
          )}
        </main>
      </div>
    </div>
  );
}

export default App;
