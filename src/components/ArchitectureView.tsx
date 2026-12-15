import React, { useState } from 'react';
import { ShieldCheck } from 'lucide-react';

interface ArchitectureViewProps {
  shizukuAuthorized: boolean;
  onToggleShizuku: () => void;
}

const COMPARISON_ROWS = [
  {
    capability: 'Deep System Settings',
    cloud: 'Basic toggles only',
    legacy: 'Strong on stock apps, rigid elsewhere',
    heyiq: 'Deep (Android settings + iQOO performance hooks)',
  },
  {
    capability: 'Third-Party App Control',
    cloud: 'Limited to official plugins',
    legacy: 'Requires app-specific integrations',
    heyiq: 'Universal (Live UI tree + vision fallback)',
  },
  {
    capability: 'In-Game Experience',
    cloud: 'Hijacks full screen',
    legacy: 'Hijacks full screen',
    heyiq: 'Floating pill, zero game interruption',
  },
  {
    capability: 'Offline Command Speed',
    cloud: 'Mostly cloud-dependent',
    legacy: 'Mixed latency',
    heyiq: 'Sub-200ms local router for system tasks',
  },
  {
    capability: 'Thermal / Hardware Reflex',
    cloud: 'None',
    legacy: 'None',
    heyiq: 'Proactive triggers (temp, battery, RAM)',
  },
  {
    capability: 'Custom Automations',
    cloud: 'Static voice routines',
    legacy: 'Manual step-by-step rule builders',
    heyiq: 'Record-once UI macros with self-healing replay',
  },
];

export const ArchitectureView: React.FC<ArchitectureViewProps> = ({
  shizukuAuthorized,
  onToggleShizuku,
}) => {
  const [bannerError, setBannerError] = useState(false);

  return (
    <div className="flex flex-col gap-6">
      {/* Original Repository Banner Card */}
      <section
        aria-label="Hey iQ Overview"
        className="rounded-xl border border-white/10 bg-[#13151A] p-6"
      >
        <div className="grid grid-cols-1 items-center gap-6 lg:grid-cols-12">
          <div className="lg:col-span-7">
            {!bannerError ? (
              <img
                src="/assets/banner.svg"
                alt="HEY IQ - Performance-First OS Agent for iQOO"
                referrerPolicy="no-referrer"
                onError={() => setBannerError(true)}
                className="w-full max-w-[680px] rounded-lg"
              />
            ) : (
              <div className="rounded-lg border border-[#FFD100]/40 bg-[#0B0C0E] p-6">
                <p className="font-display text-2xl font-bold text-[#FFD100]">HEY iQ</p>
                <p className="mt-1 font-mono text-xs text-[#FFF3B0]">
                  iQOO Personal Assistant · Performance-First OS Agent
                </p>
              </div>
            )}
          </div>
          <div className="lg:col-span-5">
            <h2 className="font-display text-xl font-semibold text-[#F4F5F7]">
              Built for the iQOO Builder Cup
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[#9CA3AF]">
              An on-device OS agent that operates your phone—from deep hardware toggles and
              proactive thermal management to clicking through third-party apps—without kicking you
              out of your game.
            </p>
            <p className="mt-4 font-mono text-xs text-[#D1D5DB]">
              Android 10–15 (API 29–35) · Kotlin 2.0+ · Jetpack Compose Floating HUD · Shizuku + AccessibilityService
            </p>
          </div>
        </div>
      </section>

      {/* Interactive 3-Tier Execution Waterfall */}
      <section
        aria-label="3-Tier Permission Fallback Waterfall"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-white/8 pb-3">
          <div>
            <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
              3-Tier Permission & Execution Fallback Waterfall
            </h3>
            <p className="text-xs text-[#9CA3AF]">
              Guarantees stock, non-rooted Android 13+ reliability across standard and restricted
              system toggles.
            </p>
          </div>
          <button
            type="button"
            onClick={onToggleShizuku}
            className="whitespace-nowrap rounded-lg border border-white/12 bg-[#1A1D24] px-3 py-1.5 text-xs font-medium text-[#F4F5F7] transition-colors hover:border-[#FFD100]/60 hover:text-[#FFD100]"
          >
            Shizuku Authorization: {shizukuAuthorized ? 'Authorized' : 'Revoked'}
          </button>
        </div>

        <div className="mt-4 grid grid-cols-1 gap-4 md:grid-cols-3">
          <div className="rounded-lg border border-emerald-500/35 bg-[#121A16] p-4">
            <p className="font-mono text-xs font-semibold text-emerald-400">
              Tier 1 · Standard Android API
            </p>
            <p className="mt-1.5 text-sm font-semibold text-[#F4F5F7]">Direct Intent & Managers</p>
            <p className="mt-1 text-xs text-[#9CA3AF]">
              Handles AudioManager, Do Not Disturb, display brightness, and AlarmClock intents
              natively in under 40ms.
            </p>
          </div>

          <div
            className={`rounded-lg border p-4 transition-colors ${
              shizukuAuthorized
                ? 'border-[#FFD100]/60 bg-[#1C1A10]'
                : 'border-white/8 bg-[#15171D] opacity-65'
            }`}
          >
            <p className="font-mono text-xs font-semibold text-[#FFD100]">
              Tier 2 · Shizuku Binder Shell
            </p>
            <p className="mt-1.5 text-sm font-semibold text-[#F4F5F7]">
              {shizukuAuthorized ? 'Active for Restricted Toggles' : 'Skipped (Unauthorized)'}
            </p>
            <p className="mt-1 text-xs text-[#9CA3AF]">
              Silent instant toggles for Wi-Fi, Monster Mode governor, refresh rate lock, and
              bypass charging without root.
            </p>
          </div>

          <div
            className={`rounded-lg border p-4 transition-colors ${
              !shizukuAuthorized
                ? 'border-sky-400/60 bg-[#111A24]'
                : 'border-white/8 bg-[#15171D]'
            }`}
          >
            <p className="font-mono text-xs font-semibold text-sky-400">
              Tier 3 · Accessibility Auto-Tap
            </p>
            <p className="mt-1.5 text-sm font-semibold text-[#F4F5F7]">
              {!shizukuAuthorized ? 'Active Fallback Engine' : 'Standby Safety Net'}
            </p>
            <p className="mt-1 text-xs text-[#9CA3AF]">
              Automatically expands and taps Quick-Settings tiles via AccessibilityService whenever
              Shizuku is unavailable.
            </p>
          </div>
        </div>
      </section>

      {/* Capability Comparison Matrix */}
      <section
        aria-label="Assistant Capability Comparison"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5"
      >
        <div className="mb-4 flex items-center gap-2">
          <ShieldCheck className="h-4 w-4 text-[#FFD100]" aria-hidden="true" />
          <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
            How Hey iQ Stacks Up Against Other AI Assistants
          </h3>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead>
              <tr className="border-b border-white/10 text-[#9CA3AF]">
                <th className="py-3 pr-4 font-semibold text-[#F4F5F7]">Capability</th>
                <th className="py-3 pr-4 font-medium">Conventional Cloud Assistants</th>
                <th className="py-3 pr-4 font-medium">Legacy Built-In Assistants</th>
                <th className="py-3 font-semibold text-[#FFD100]">Hey iQ (iQOO Native Agent)</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-white/8">
              {COMPARISON_ROWS.map((row) => (
                <tr key={row.capability} className="hover:bg-white/[0.02]">
                  <td className="py-3 pr-4 font-medium text-[#F4F5F7]">{row.capability}</td>
                  <td className="py-3 pr-4 text-[#9CA3AF]">{row.cloud}</td>
                  <td className="py-3 pr-4 text-[#9CA3AF]">{row.legacy}</td>
                  <td className="py-3 font-medium text-[#F4F5F7]">{row.heyiq}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* Generated Android Kotlin 2.0+ Skeleton Inventory */}
      <section
        aria-label="Android Project Skeleton Modules"
        className="rounded-xl border border-white/10 bg-[#13151A] p-5"
      >
        <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2 border-b border-white/8 pb-3">
          <h3 className="font-display text-base font-semibold text-[#F4F5F7]">
            Android Studio Project Skeleton (com.heyiq)
          </h3>
          <span className="font-mono text-xs text-[#9CA3AF]">
            Kotlin 2.0 · Jetpack Compose · minSdk 29 / targetSdk 35 · Room KSP
          </span>
        </div>
        <div className="grid grid-cols-1 gap-3 text-xs sm:grid-cols-2 lg:grid-cols-3">
          {[
            { pkg: 'overlay/', files: 'FloatingPillService.kt · FloatingPillUi.kt', role: 'Lifecycle + SavedState + ViewModelStore Compose HUD' },
            { pkg: 'router/', files: 'IntentRouter.kt · CommandResult.kt', role: 'Sub-200ms offline matcher + cloud escalation' },
            { pkg: 'agent/', files: 'AgentOrchestrator.kt · CloudPlannerClient.kt · AgentAction.kt', role: 'OkHttp/Retrofit tool-calling loop & pill sync' },
            { pkg: 'accessibility/', files: 'HeyIqAccessibilityService.kt · UiTreeParser.kt · MacroRecorder.kt', role: 'Compact JSON UI tree, gestures & macro capture' },
            { pkg: 'hardware/', files: 'SystemControlExecutor.kt · ShizukuBridge.kt · ThermalBatteryMonitor.kt', role: '3-tier waterfall & 42°C battery temp watchdog' },
            { pkg: 'voice/ & camera/', files: 'VoiceCommandManager.kt · WakeWordEngine.kt · CameraIntelligenceActivity.kt', role: 'SpeechRecognizer Flow, KWS stub, CameraX + ML Kit' },
            { pkg: 'storage/', files: 'HeyIqDatabase.kt · Entities.kt · Daos.kt', role: 'Room SQLite for macros, preferences & logs' },
            { pkg: 'ui/', files: 'DashboardScreen.kt · DashboardViewModel.kt · PermissionHelper.kt · theme/', role: 'Carbon Black + iQOO Yellow Material 3 console' },
            { pkg: 'config/', files: 'build.gradle.kts · libs.versions.toml · AndroidManifest.xml', role: 'Version Catalog, BuildConfig.LLM_API_KEY & FGS specialUse' },
          ].map((mod) => (
            <div key={mod.pkg} className="rounded-lg border border-white/8 bg-[#181B22] p-3.5">
              <p className="font-mono font-semibold text-[#FFD100]">{mod.pkg}</p>
              <p className="mt-1 font-mono text-[11px] text-[#D1D5DB]">{mod.files}</p>
              <p className="mt-1.5 text-[#9CA3AF]">{mod.role}</p>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
};
