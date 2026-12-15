import React, { useState } from 'react';
import { Circle, Play, Plus, RefreshCw, Save, Trash2, Wand2 } from 'lucide-react';
import {
  compileMacroSteps,
  RECORDABLE_ACTION_PALETTE,
  simulateMacroReplay,
} from '../engine/macros';
import type { MacroReplayTrace, RawRecordedAction, SavedMacro } from '../engine/types';

interface MacroStudioViewProps {
  macros: SavedMacro[];
  onSaveMacro: (macro: SavedMacro) => void;
  onUpdateMacro: (macro: SavedMacro) => void;
  onDeleteMacro: (macroId: string) => void;
}

export const MacroStudioView: React.FC<MacroStudioViewProps> = ({
  macros,
  onSaveMacro,
  onUpdateMacro,
  onDeleteMacro,
}) => {
  const [isRecording, setIsRecording] = useState(false);
  const [recordedActions, setRecordedActions] = useState<RawRecordedAction[]>([]);
  const [macroName, setMacroName] = useState('');
  const [voiceTrigger, setVoiceTrigger] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [simulateUiChange, setSimulateUiChange] = useState(false);
  const [lastReplay, setLastReplay] = useState<MacroReplayTrace | null>(null);

  const compiledPreview = compileMacroSteps(recordedActions);

  const handleToggleRecord = () => {
    if (isRecording) {
      setIsRecording(false);
    } else {
      setIsRecording(true);
      setRecordedActions([]);
      setFormError(null);
    }
  };

  const handleCaptureAction = (action: RawRecordedAction) => {
    if (!isRecording) return;
    setRecordedActions((prev) => [
      ...prev,
      { ...action, id: `${action.id}-${prev.length + 1}` },
    ]);
    if (formError) setFormError(null);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    if (recordedActions.length === 0) {
      setFormError('Record at least one app interaction before saving the macro.');
      return;
    }
    if (!macroName.trim() || !voiceTrigger.trim()) {
      setFormError('Provide both a macro name and a voice trigger phrase.');
      return;
    }

    const newMacro: SavedMacro = {
      id: `macro-${Date.now()}`,
      name: macroName.trim(),
      voiceTrigger: voiceTrigger.trim(),
      steps: compileMacroSteps(recordedActions),
      createdAt: 'Saved in local Room DB',
      runCount: 0,
      healedCount: 0,
    };

    onSaveMacro(newMacro);
    setIsRecording(false);
    setRecordedActions([]);
    setMacroName('');
    setVoiceTrigger('');
    setFormError(null);
  };

  const handleReplay = (macro: SavedMacro) => {
    const trace = simulateMacroReplay(macro, simulateUiChange);
    setLastReplay(trace);
    onUpdateMacro(trace.updatedMacro);
  };

  return (
    <div className="grid grid-cols-1 items-start gap-6 xl:grid-cols-12">
      {/* Left 7 Columns: Recorder & Compiler */}
      <div className="flex flex-col gap-6 xl:col-span-7">
        <section
          aria-label="Macro Recorder and Selector Compiler"
          className="rounded-xl border border-white/10 bg-[#13151A] p-5"
        >
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-white/8 pb-4">
            <div>
              <h2 className="font-display text-lg font-semibold text-[#F4F5F7]">
                Show Once, Automate Forever
              </h2>
              <p className="mt-0.5 text-sm text-[#9CA3AF]">
                Record real UI taps once. The Macro Compiler strips brittle screen coordinates into
                resilient AccessibilityNodeInfo selectors.
              </p>
            </div>
            <button
              type="button"
              onClick={handleToggleRecord}
              className={`inline-flex shrink-0 items-center gap-2 whitespace-nowrap rounded-lg px-4 py-2 text-xs font-semibold transition-colors ${
                isRecording
                  ? 'border border-red-500/60 bg-red-500/15 text-red-300 hover:bg-red-500/25'
                  : 'bg-[#FFD100] text-[#0B0C0E] hover:bg-[#FFE047]'
              }`}
            >
              <Circle
                className={`h-3 w-3 ${isRecording ? 'fill-red-400 text-red-400' : 'fill-[#0B0C0E]'}`}
                aria-hidden="true"
              />
              {isRecording ? 'Stop Recording' : 'Start Recording'}
            </button>
          </div>

          {/* Interactive Simulated App Actions Palette */}
          <div className="mt-4">
            <p className="mb-2.5 text-xs font-medium text-[#9CA3AF]">
              {isRecording
                ? 'Recording active — tap simulated app actions below to capture nodes:'
                : 'Start recording to capture UI interactions across installed apps:'}
            </p>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {RECORDABLE_ACTION_PALETTE.map((action) => (
                <button
                  key={action.id}
                  type="button"
                  disabled={!isRecording}
                  onClick={() => handleCaptureAction(action)}
                  className={`flex items-start justify-between gap-2 rounded-lg border px-3.5 py-2.5 text-left transition-colors ${
                    isRecording
                      ? 'border-white/12 bg-[#181B22] text-[#F4F5F7] hover:border-[#FFD100]/60'
                      : 'cursor-not-allowed border-white/6 bg-[#101216] text-[#6B7280]'
                  }`}
                >
                  <div>
                    <p className="text-xs font-semibold">{action.appName}</p>
                    <p className="mt-0.5 text-[11px] opacity-85">{action.label}</p>
                  </div>
                  <Plus className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                </button>
              ))}
            </div>
          </div>

          {/* Live Compiled Selector Output */}
          {recordedActions.length > 0 && (
            <div className="mt-5 border-t border-white/8 pt-4">
              <div className="mb-2 flex items-center justify-between text-xs">
                <span className="font-medium text-[#F4F5F7]">
                  Compiled Selector Sequence ({compiledPreview.length} steps)
                </span>
                <span className="font-mono text-[11px] text-emerald-400">
                  Hardcoded (x, y) coords stripped
                </span>
              </div>
              <ol className="space-y-1.5 font-mono text-[11px]">
                {compiledPreview.map((step, index) => {
                  const raw = recordedActions[index];
                  return (
                    <li
                      key={step.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-white/8 bg-[#0B0C0E] px-3 py-2 text-[#D1D5DB]"
                    >
                      <span>
                        0{index + 1}. [{step.appName}] {step.selector}
                      </span>
                      <span className="text-[#6B7280] line-through">
                        ({raw.rawX}, {raw.rawY})
                      </span>
                    </li>
                  );
                })}
              </ol>
            </div>
          )}

          {/* Save Macro Form */}
          <form onSubmit={handleSave} className="mt-5 border-t border-white/8 pt-4">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label
                  htmlFor="macro-name-input"
                  className="mb-1 block text-xs font-medium text-[#D1D5DB]"
                >
                  Macro Name
                </label>
                <input
                  id="macro-name-input"
                  type="text"
                  value={macroName}
                  onChange={(e) => setMacroName(e.target.value)}
                  placeholder="e.g. Friday Dinner Split"
                  className="w-full rounded-lg border border-white/12 bg-[#0B0C0E] px-3 py-2 text-xs text-[#F4F5F7] placeholder:text-[#6B7280] focus:border-[#FFD100] focus:outline-none"
                />
              </div>
              <div>
                <label
                  htmlFor="macro-trigger-input"
                  className="mb-1 block text-xs font-medium text-[#D1D5DB]"
                >
                  Custom Voice Phrase
                </label>
                <input
                  id="macro-trigger-input"
                  type="text"
                  value={voiceTrigger}
                  onChange={(e) => setVoiceTrigger(e.target.value)}
                  placeholder="e.g. Hey iQ, split my dinner bill"
                  className="w-full rounded-lg border border-white/12 bg-[#0B0C0E] px-3 py-2 text-xs text-[#F4F5F7] placeholder:text-[#6B7280] focus:border-[#FFD100] focus:outline-none"
                />
              </div>
            </div>
            {formError && (
              <p role="alert" className="mt-2 text-xs text-red-400">
                {formError}
              </p>
            )}
            <div className="mt-3 flex justify-end">
              <button
                type="submit"
                className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-lg bg-[#FFD100] px-4 py-2 text-xs font-semibold text-[#0B0C0E] transition-colors hover:bg-[#FFE047]"
              >
                <Save className="h-3.5 w-3.5" aria-hidden="true" />
                Save to Room DB
              </button>
            </div>
          </form>
        </section>

        {/* Replay Trace Output */}
        {lastReplay && (
          <section
            aria-label="Macro Replay Trace"
            className="rounded-xl border border-white/10 bg-[#13151A] p-5"
          >
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/8 pb-3">
              <div className="flex items-center gap-2">
                <Wand2 className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
                <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
                  Replay Trace · {lastReplay.macroName}
                </h3>
              </div>
              <span
                data-testid="replay-mode-label"
                className={`font-mono text-xs tabular-nums ${
                  lastReplay.usedCloudVision ? 'text-[#FFD100]' : 'text-emerald-400'
                }`}
              >
                {lastReplay.usedCloudVision
                  ? `Self-Healed via Vision · ${lastReplay.totalLatencyMs}ms`
                  : `Zero-Cloud Fast Replay · ${lastReplay.totalLatencyMs}ms`}
              </span>
            </div>

            <p className="mt-3 text-xs text-[#D1D5DB]">{lastReplay.summary}</p>

            <ol className="mt-3 divide-y divide-white/8">
              {lastReplay.steps.map((step, index) => (
                <li key={step.id} className="py-2.5 text-xs">
                  <div className="flex items-baseline justify-between gap-2">
                    <span className="font-medium text-[#F4F5F7]">
                      0{index + 1}. {step.stage}
                    </span>
                    <span className="font-mono tabular-nums text-[#9CA3AF]">
                      +{step.latencyMs}ms
                    </span>
                  </div>
                  <p className="mt-0.5 text-[#9CA3AF]">{step.detail}</p>
                </li>
              ))}
            </ol>
          </section>
        )}
      </div>

      {/* Right 5 Columns: Saved Room DB Macros */}
      <section
        aria-label="Saved Room DB Macros"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5 xl:col-span-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/8 pb-3">
          <div>
            <h2 className="font-display text-base font-semibold text-[#F4F5F7]">
              Local Room DB Macros
            </h2>
            <p className="text-xs text-[#9CA3AF]">
              Private on-device routines · Replay with live node verification
            </p>
          </div>
        </div>

        {/* Self-Healing Simulation Toggle */}
        <div className="mt-4 flex items-center justify-between gap-3 rounded-lg border border-white/10 bg-[#181B22] px-3.5 py-2.5">
          <div>
            <p className="text-xs font-semibold text-[#F4F5F7]">Simulate App UI Layout Change</p>
            <p className="text-[11px] text-[#9CA3AF]">
              Triggers Cloud Vision Fallback to self-heal broken selectors
            </p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={simulateUiChange}
            onClick={() => setSimulateUiChange((prev) => !prev)}
            className={`shrink-0 whitespace-nowrap rounded-md border px-3 py-1.5 font-mono text-xs font-semibold transition-colors ${
              simulateUiChange
                ? 'border-[#FFD100] bg-[#FFD100] text-[#0B0C0E]'
                : 'border-white/15 bg-[#0B0C0E] text-[#9CA3AF]'
            }`}
          >
            {simulateUiChange ? 'CHANGED' : 'NORMAL'}
          </button>
        </div>

        {macros.length === 0 ? (
          <div className="py-10 text-center text-xs text-[#9CA3AF]">
            No saved macros in Room DB. Record your first workflow on the left.
          </div>
        ) : (
          <ul className="mt-4 divide-y divide-white/8">
            {macros.map((macro) => (
              <li key={macro.id} className="py-4 first:pt-1 last:pb-0">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <h3 className="text-sm font-semibold text-[#F4F5F7]">{macro.name}</h3>
                    <p className="mt-0.5 text-xs text-[#FFD100]">"{macro.voiceTrigger}"</p>
                    <p className="mt-1 font-mono text-[11px] tabular-nums text-[#9CA3AF]">
                      {macro.steps.length} steps · {macro.runCount} runs · {macro.healedCount}{' '}
                      self-heals
                    </p>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => handleReplay(macro)}
                      aria-label={`Replay '${macro.name}'`}
                      className="inline-flex items-center gap-1 whitespace-nowrap rounded-md bg-[#FFD100] px-3 py-1.5 text-xs font-semibold text-[#0B0C0E] transition-colors hover:bg-[#FFE047]"
                    >
                      {simulateUiChange ? (
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                      ) : (
                        <Play className="h-3.5 w-3.5" aria-hidden="true" />
                      )}
                      Replay
                    </button>
                    <button
                      type="button"
                      onClick={() => onDeleteMacro(macro.id)}
                      aria-label={`Delete '${macro.name}'`}
                      className="rounded-md border border-white/10 p-1.5 text-[#9CA3AF] transition-colors hover:border-red-400/50 hover:text-red-400"
                    >
                      <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                  </div>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
};
