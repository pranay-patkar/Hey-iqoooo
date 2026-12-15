import type {
  CommandResult,
  DeviceState,
  ExecutionStep,
  ExecutionTier,
  RefreshRate,
  RoutePath,
  SavedMacro,
} from './types';

export type HardwareActionKind =
  | 'dnd'
  | 'brightness'
  | 'alarm'
  | 'wifi'
  | 'monster_mode'
  | 'bypass_charging'
  | 'refresh_rate';

const STANDARD_API_ACTIONS: ReadonlySet<HardwareActionKind> = new Set([
  'dnd',
  'brightness',
  'alarm',
]);

export function createInitialDeviceState(): DeviceState {
  return {
    foregroundApp: 'BGMI · Ranked Match (Fullscreen)',
    isGameActive: true,
    monsterMode: false,
    dndEnabled: false,
    wifiEnabled: true,
    brightness: 78,
    refreshRate: 144,
    batteryTempC: 39.2,
    batteryPercent: 74,
    isCharging: false,
    bypassCharging: false,
    backgroundSyncCapped: false,
    ramTrimmedMb: 0,
    shizukuAuthorized: true,
    accessibilityEnabled: true,
    alarmTime: null,
    lastPillToast: 'Hey iQ idle · Zero-interrupt gaming overlay ready',
    messages: [
      {
        id: 'msg-rahul',
        sender: 'Rahul',
        app: 'WhatsApp',
        text: 'Are you hopping on after this match?',
        timestamp: '2m ago',
      },
      {
        id: 'msg-cab',
        sender: 'Uber Driver · Ramesh',
        app: 'Uber',
        text: 'Arriving in 6 mins at Gate 4',
        timestamp: '1m ago',
      },
    ],
  };
}

export function resolveExecutionTier(
  action: HardwareActionKind,
  shizukuAuthorized: boolean
): ExecutionTier {
  if (STANDARD_API_ACTIONS.has(action)) {
    return 'tier1_standard_api';
  }
  return shizukuAuthorized ? 'tier2_shizuku_binder' : 'tier3_accessibility_tap';
}

export function formatTierLabel(tier: ExecutionTier): string {
  switch (tier) {
    case 'tier1_standard_api':
      return 'Tier 1 · Standard Android API';
    case 'tier2_shizuku_binder':
      return 'Tier 2 · Shizuku Binder Shell';
    case 'tier3_accessibility_tap':
      return 'Tier 3 · Accessibility Quick-Settings Tap';
  }
}

function tierLatencyMs(tier: ExecutionTier): number {
  switch (tier) {
    case 'tier1_standard_api':
      return 34;
    case 'tier2_shizuku_binder':
      return 58;
    case 'tier3_accessibility_tap':
      return 128;
  }
}

export function routeCommand(
  rawCommand: string,
  currentState: DeviceState,
  savedMacros: SavedMacro[] = []
): CommandResult {
  const command = rawCommand.trim();
  const lower = command.toLowerCase();
  const nextState: DeviceState = {
    ...currentState,
    messages: currentState.messages.map((m) => ({ ...m })),
  };
  const steps: ExecutionStep[] = [];
  const summaryParts: string[] = [];

  // 0. Input layer capture
  steps.push({
    id: 'step-input',
    stage: 'Offline STT + Screen Context',
    detail: `Captured "${command}" while keeping ${nextState.foregroundApp} focused.`,
    latencyMs: 28,
    layer: 'edge',
  });

  // 1. Check saved voice macros first (zero-cloud local Room DB match)
  const matchedMacro = savedMacros.find((m) => {
    const triggerClean = m.voiceTrigger.toLowerCase().replace(/^hey iq,?\s*/i, '').trim();
    const cmdClean = lower.replace(/^hey iq,?\s*/i, '').trim();
    return triggerClean.length > 0 && (cmdClean.includes(triggerClean) || triggerClean.includes(cmdClean));
  });

  if (matchedMacro) {
    steps.push({
      id: 'step-macro-match',
      stage: 'Local Room DB Macro Match',
      detail: `Matched compiled macro "${matchedMacro.name}" (${matchedMacro.steps.length} resilient selectors).`,
      latencyMs: 22,
      layer: 'edge',
    });
    matchedMacro.steps.forEach((ms, idx) => {
      steps.push({
        id: `step-macro-${idx}`,
        stage: `Replay Step ${idx + 1} · ${ms.appName}`,
        detail: `${ms.actionType.toUpperCase()} node ${ms.selector}`,
        latencyMs: 36,
        layer: 'accessibility',
        xmlNode: `<node package="${ms.appPackage}" resource-id="${ms.selector}" text="${ms.fallbackText}" />`,
      });
    });
    const pillSummary = `Macro done: ${matchedMacro.name}`;
    nextState.lastPillToast = pillSummary;
    return {
      id: `cmd-${Date.now()}`,
      command,
      route: 'local_edge',
      totalLatencyMs: steps.reduce((acc, s) => acc + s.latencyMs, 0),
      offlineCapable: true,
      pillSummary,
      steps,
      nextState,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' }),
    };
  }

  // 2. Local Edge Router — parse hardware & OS toggles (<200ms offline)
  let hasLocalAction = false;
  let hasCloudAction = false;

  // Monster Mode
  if (lower.includes('monster')) {
    hasLocalAction = true;
    const enable = !lower.includes('off') && !lower.includes('disable');
    const tier = resolveExecutionTier('monster_mode', nextState.shizukuAuthorized);
    nextState.monsterMode = enable;
    if (enable) {
      nextState.refreshRate = 144;
    }
    steps.push({
      id: 'step-monster',
      stage: enable ? 'Enable Monster Mode' : 'Disable Monster Mode',
      detail: `${formatTierLabel(tier)} → iQOO performance governor ${enable ? 'locked to peak clocks (144Hz)' : 'restored to balanced'}.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push(enable ? 'Monster Mode ON' : 'Monster Mode OFF');
  }

  // DND
  if (lower.includes('dnd') || lower.includes('do not disturb')) {
    hasLocalAction = true;
    const enable = !lower.includes('off') && !lower.includes('disable');
    const tier = resolveExecutionTier('dnd', nextState.shizukuAuthorized);
    nextState.dndEnabled = enable;
    steps.push({
      id: 'step-dnd',
      stage: enable ? 'Enable Do Not Disturb' : 'Disable Do Not Disturb',
      detail: `${formatTierLabel(tier)} → NotificationManager interruption filter updated immediately.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push(enable ? 'DND ON' : 'DND OFF');
  }

  // Wi-Fi
  if (lower.includes('wi-fi') || lower.includes('wifi')) {
    hasLocalAction = true;
    const enable = lower.includes('off') || lower.includes('disable')
      ? false
      : lower.includes('on') || lower.includes('enable')
        ? true
        : !nextState.wifiEnabled;
    const tier = resolveExecutionTier('wifi', nextState.shizukuAuthorized);
    nextState.wifiEnabled = enable;
    steps.push({
      id: 'step-wifi',
      stage: enable ? 'Enable Wi-Fi' : 'Disable Wi-Fi',
      detail:
        tier === 'tier2_shizuku_binder'
          ? 'Tier 2 · Shizuku Binder → svc wifi command dispatched silently without root.'
          : 'Tier 3 · Accessibility Quick-Settings → auto-tapped Wi-Fi tile in background shade.',
      latencyMs: tierLatencyMs(tier),
      layer: tier === 'tier3_accessibility_tap' ? 'accessibility' : 'hardware',
      tier,
    });
    summaryParts.push(enable ? 'Wi-Fi ON' : 'Wi-Fi OFF');
  }

  // Brightness
  const brightnessMatch = lower.match(/brightness[^\d]*(\d{1,3})\s*%?/);
  if (brightnessMatch || lower.includes('brightness') || lower.includes('dim screen')) {
    hasLocalAction = true;
    let target = nextState.brightness;
    if (brightnessMatch) {
      target = Math.max(10, Math.min(100, parseInt(brightnessMatch[1], 10)));
    } else if (lower.includes('dim') || lower.includes('lower') || lower.includes('down')) {
      target = Math.max(15, nextState.brightness - 20);
    } else if (lower.includes('max') || lower.includes('full')) {
      target = 100;
    } else if (lower.includes('up') || lower.includes('raise')) {
      target = Math.min(100, nextState.brightness + 20);
    }
    const tier = resolveExecutionTier('brightness', nextState.shizukuAuthorized);
    nextState.brightness = target;
    steps.push({
      id: 'step-brightness',
      stage: `Set Display Brightness to ${target}%`,
      detail: `${formatTierLabel(tier)} → Settings.System.SCREEN_BRIGHTNESS updated locally.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push(`Brightness ${target}%`);
  }

  // Refresh rate
  const hzMatch = lower.match(/(60|90|120|144)\s*hz/);
  if (hzMatch) {
    hasLocalAction = true;
    const targetHz = parseInt(hzMatch[1], 10) as RefreshRate;
    const tier = resolveExecutionTier('refresh_rate', nextState.shizukuAuthorized);
    nextState.refreshRate = targetHz;
    steps.push({
      id: 'step-hz',
      stage: `Switch Refresh Rate to ${targetHz}Hz`,
      detail: `${formatTierLabel(tier)} → DisplayManager peak refresh rate locked at ${targetHz}Hz.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push(`${targetHz}Hz`);
  }

  // Bypass charging
  if (lower.includes('bypass') || lower.includes('cool down') || lower.includes('thermal')) {
    hasLocalAction = true;
    const tier = resolveExecutionTier('bypass_charging', nextState.shizukuAuthorized);
    nextState.bypassCharging = true;
    nextState.backgroundSyncCapped = true;
    steps.push({
      id: 'step-bypass',
      stage: 'Activate Bypass Charging',
      detail: `${formatTierLabel(tier)} → Routing wall power straight to motherboard, bypassing battery cell.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push('Bypass Charging ON');
  }

  // Alarm
  const alarmMatch = lower.match(/alarm(?:\s+for)?\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm)?)/i);
  if (alarmMatch || lower.includes('alarm')) {
    hasLocalAction = true;
    const alarmVal = alarmMatch ? alarmMatch[1].toUpperCase() : '7:00 AM';
    const tier = resolveExecutionTier('alarm', nextState.shizukuAuthorized);
    nextState.alarmTime = alarmVal;
    steps.push({
      id: 'step-alarm',
      stage: `Set Alarm for ${alarmVal}`,
      detail: `${formatTierLabel(tier)} → AlarmClock.ACTION_SET_ALARM dispatched silently.`,
      latencyMs: tierLatencyMs(tier),
      layer: 'hardware',
      tier,
    });
    summaryParts.push(`Alarm ${alarmVal}`);
  }

  // 3. Multi-Step / Cross-App Cloud Planner Escalation
  if (lower.includes('whatsapp') || lower.includes('rahul') || lower.includes('reply')) {
    hasCloudAction = true;
    const quotedReplyMatch = command.match(/(?:tell him|reply|say)\s+"([^"]+)"/i);
    const plainReplyMatch = command.match(/(?:tell him|reply|say)\s+([^,]+)/i);
    const extractedReply = quotedReplyMatch?.[1] ?? plainReplyMatch?.[1];
    const replyText = extractedReply
      ? extractedReply.replace(/\s+and\s+(?:switch|turn).*$/i, '').trim()
      : 'Joining in 10 mins';

    steps.push({
      id: 'step-cloud-plan',
      stage: 'Escalate to Cloud Planner LLM',
      detail: 'Decomposed cross-app WhatsApp reply intent into 2 AccessibilityNodeInfo tool calls.',
      latencyMs: 310,
      layer: 'cloud',
    });
    steps.push({
      id: 'step-acc-read',
      stage: 'Read Live UI Tree (AccessibilityNodeInfo)',
      detail: 'Located active WhatsApp notification from Rahul: "Are you hopping on after this match?"',
      latencyMs: 48,
      layer: 'accessibility',
      xmlNode: '<node package="com.whatsapp" resource-id="android:id/text" text="Rahul: Are you hopping on after this match?" />',
    });
    steps.push({
      id: 'step-acc-reply',
      stage: 'Dispatch Inline Reply Action',
      detail: `Injected "${replyText}" into RemoteInput node without minimizing ${nextState.foregroundApp}.`,
      latencyMs: 62,
      layer: 'accessibility',
      xmlNode: `<node package="com.whatsapp" resource-id="com.whatsapp:id/direct_reply_input" action="ACTION_SET_TEXT" value="${replyText}" />`,
    });

    const rahulMsg = nextState.messages.find((m) => m.sender === 'Rahul');
    if (rahulMsg) {
      rahulMsg.reply = replyText;
    }
    summaryParts.unshift('Replied to Rahul');
  } else if (lower.includes('eta') || lower.includes('cab') || lower.includes('uber') || lower.includes('ride')) {
    hasCloudAction = true;
    steps.push({
      id: 'step-cloud-eta',
      stage: 'Escalate to Cloud Planner LLM',
      detail: 'Planned cross-app sequence: Read Uber map ETA → Paste into Squad WhatsApp group.',
      latencyMs: 340,
      layer: 'cloud',
    });
    steps.push({
      id: 'step-vision-fallback',
      stage: 'Screenshot + Vision Fallback (Custom Canvas)',
      detail: 'Uber map canvas exposed no XML text node; Vision parser extracted "ETA 6 mins · Gate 4".',
      latencyMs: 280,
      layer: 'vision',
      xmlNode: '<node package="com.ubercab" class="android.opengl.GLSurfaceView" text="" fallback="VISION_OCR: 6 mins" />',
    });
    steps.push({
      id: 'step-eta-send',
      stage: 'Dispatch Group Chat Paste & Send',
      detail: 'Sent "Cab arriving in 6 mins at Gate 4" to Squad chat via background Accessibility action.',
      latencyMs: 74,
      layer: 'accessibility',
      xmlNode: '<node package="com.whatsapp" resource-id="com.whatsapp:id/send" action="ACTION_CLICK" />',
    });
    nextState.messages.unshift({
      id: `msg-eta-${Date.now()}`,
      sender: 'Squad Chat',
      app: 'WhatsApp',
      text: 'Shared live cab ETA via Vision Fallback',
      reply: 'Cab arriving in 6 mins at Gate 4',
      timestamp: 'Just now',
    });
    summaryParts.unshift('Shared Uber ETA (6 mins)');
  } else if (!hasLocalAction) {
    // General cloud fallback for arbitrary multi-step prompt
    hasCloudAction = true;
    steps.push({
      id: 'step-cloud-generic',
      stage: 'Escalate to Cloud Planner LLM',
      detail: `Parsed "${command}" into live Accessibility UI action plan.`,
      latencyMs: 325,
      layer: 'cloud',
    });
    steps.push({
      id: 'step-acc-generic',
      stage: 'AccessibilityNodeInfo Tree Verification',
      detail: 'Inspected foreground hierarchy and executed non-intrusive background task.',
      latencyMs: 65,
      layer: 'accessibility',
      xmlNode: '<node package="com.heyiq.agent" resource-id="com.heyiq:id/task_runner" status="COMPLETED" />',
    });
    summaryParts.push(`Completed: ${command.slice(0, 38)}`);
  }

  const route: RoutePath =
    hasLocalAction && hasCloudAction
      ? 'hybrid_chain'
      : hasCloudAction
        ? 'cloud_planner'
        : 'local_edge';

  const pillSummary = summaryParts.join(' & ');
  nextState.lastPillToast = pillSummary;

  return {
    id: `cmd-${Date.now()}`,
    command,
    route,
    totalLatencyMs: steps.reduce((acc, s) => acc + s.latencyMs, 0),
    offlineCapable: !hasCloudAction,
    pillSummary,
    steps,
    nextState,
    timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' }),
  };
}
