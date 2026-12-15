import type {
  CompiledMacroStep,
  ExecutionStep,
  MacroReplayTrace,
  RawRecordedAction,
  SavedMacro,
} from './types';

export const RECORDABLE_ACTION_PALETTE: RawRecordedAction[] = [
  {
    id: 'act-copy-bill',
    appPackage: 'com.google.android.apps.nbu.paisa.user',
    appName: 'GPay',
    actionType: 'copy',
    label: 'Copy latest dinner total (₹1,840)',
    resourceId: 'com.gpay:id/txn_amount_value',
    rawX: 540,
    rawY: 612,
  },
  {
    id: 'act-split-calc',
    appPackage: 'com.iqoo.calculator',
    appName: 'Calculator',
    actionType: 'tap',
    label: 'Divide total by 4 friends (₹460 each)',
    resourceId: 'com.iqoo.calculator:id/op_div_4',
    rawX: 782,
    rawY: 1440,
  },
  {
    id: 'act-open-whatsapp',
    appPackage: 'com.whatsapp',
    appName: 'WhatsApp',
    actionType: 'tap',
    label: 'Open "Weekend Squad" group thread',
    resourceId: 'com.whatsapp:id/conversations_row_contact_name',
    rawX: 312,
    rawY: 428,
  },
  {
    id: 'act-send-split',
    appPackage: 'com.whatsapp',
    appName: 'WhatsApp',
    actionType: 'send',
    label: 'Paste formatted split & tap Send',
    resourceId: 'com.whatsapp:id/send_btn',
    rawX: 988,
    rawY: 2110,
    inputText: 'Lunch split: ₹460 per person (total ₹1,840)',
  },
  {
    id: 'act-spotify-focus',
    appPackage: 'com.spotify.music',
    appName: 'Spotify',
    actionType: 'tap',
    label: 'Play "Ranked Clutch Mix" playlist',
    resourceId: 'com.spotify.music:id/play_pause_button',
    rawX: 890,
    rawY: 960,
  },
];

export function compileMacroSteps(rawActions: RawRecordedAction[]): CompiledMacroStep[] {
  return rawActions.map((action, index) => ({
    id: `compiled-${index}-${action.id}`,
    appPackage: action.appPackage,
    appName: action.appName,
    actionType: action.actionType,
    selector: action.resourceId,
    fallbackText: action.label,
    inputText: action.inputText,
    coordsStripped: true,
  }));
}

export function createSeedMacros(): SavedMacro[] {
  return [
    {
      id: 'macro-lunch-split',
      name: 'Log Lunch Split',
      voiceTrigger: 'Hey iQ, log my lunch split',
      steps: compileMacroSteps(RECORDABLE_ACTION_PALETTE.slice(0, 4)),
      createdAt: 'Saved in local Room DB',
      runCount: 4,
      healedCount: 0,
    },
    {
      id: 'macro-ranked-prep',
      name: 'Ranked Match Prep',
      voiceTrigger: 'Hey iQ, start ranked music',
      steps: compileMacroSteps([RECORDABLE_ACTION_PALETTE[4], RECORDABLE_ACTION_PALETTE[2]]),
      createdAt: 'Saved in local Room DB',
      runCount: 7,
      healedCount: 1,
    },
  ];
}

export function simulateMacroReplay(
  macro: SavedMacro,
  simulateUiLayoutChanged: boolean
): MacroReplayTrace {
  const steps: ExecutionStep[] = [
    {
      id: 'replay-load',
      stage: 'Load Compiled Macro from Room SQLite DB',
      detail: `Loaded "${macro.name}" (${macro.steps.length} coordinate-free node selectors).`,
      latencyMs: 14,
      layer: 'edge',
    },
  ];

  let usedCloudVision = false;
  const updatedSteps = macro.steps.map((step, index) => {
    const triggerBreak = simulateUiLayoutChanged && index === Math.min(1, macro.steps.length - 1);
    if (triggerBreak) {
      usedCloudVision = true;
      const healedSelector = step.selector.includes('_healed')
        ? step.selector
        : `${step.selector}_healed`;

      steps.push({
        id: `replay-miss-${index}`,
        stage: `Node Miss Detected · ${step.appName}`,
        detail: `Selector "${step.selector}" not found after app UI update. Escalating single step to Vision Fallback.`,
        latencyMs: 42,
        layer: 'accessibility',
        xmlNode: `<node package="${step.appPackage}" status="NODE_NOT_FOUND" old-id="${step.selector}" />`,
      });
      steps.push({
        id: `replay-heal-${index}`,
        stage: `Self-Heal via Cloud Vision Fallback`,
        detail: `Located target visually ("${step.fallbackText}"), rebound selector to "${healedSelector}", and updated Room DB.`,
        latencyMs: 265,
        layer: 'vision',
        xmlNode: `<node package="${step.appPackage}" resource-id="${healedSelector}" self-healed="true" />`,
      });
      return {
        ...step,
        selector: healedSelector,
      };
    }

    steps.push({
      id: `replay-ok-${index}`,
      stage: `Live Node Verify & Dispatch · ${step.appName}`,
      detail: `${step.actionType.toUpperCase()} "${step.fallbackText}" via ${step.selector}`,
      latencyMs: 38,
      layer: 'accessibility',
      xmlNode: `<node package="${step.appPackage}" resource-id="${step.selector}" verified="true" />`,
    });
    return step;
  });

  const updatedMacro: SavedMacro = {
    ...macro,
    steps: updatedSteps,
    runCount: macro.runCount + 1,
    healedCount: macro.healedCount + (usedCloudVision ? 1 : 0),
  };

  const totalLatencyMs = steps.reduce((sum, s) => sum + s.latencyMs, 0);

  return {
    macroId: macro.id,
    macroName: macro.name,
    usedCloudVision,
    totalLatencyMs,
    updatedMacro,
    steps,
    summary: usedCloudVision
      ? `Self-healed & completed "${macro.name}" in ${totalLatencyMs}ms (new selector saved to Room DB)`
      : `Zero-cloud fast replay of "${macro.name}" completed in ${totalLatencyMs}ms`,
  };
}
