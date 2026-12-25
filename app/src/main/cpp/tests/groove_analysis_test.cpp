#include "audio_analysis.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <vector>

namespace {

constexpr double kSampleRate = 11025.0;
constexpr double kPi = 3.14159265358979323846;

void AddKick(std::vector<float>& pcm, double timeSec, float amp = 0.9f) {
  const size_t start = static_cast<size_t>(timeSec * kSampleRate);
  const size_t len = static_cast<size_t>(0.16 * kSampleRate);
  double phase = 0.0;
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = i / kSampleRate;
    const double freq = 52.0 + 120.0 * std::exp(-t * 30.0);
    phase += 2.0 * kPi * freq / kSampleRate;
    const double env = std::exp(-t * 16.0);
    const double click = std::exp(-t * 120.0) * 0.35 * std::sin(2.0 * kPi * 1200.0 * t);
    pcm[start + i] += static_cast<float>(amp * (env * std::sin(phase) + click));
  }
}

void AddSnare(std::vector<float>& pcm, double timeSec, float amp = 0.45f) {
  const size_t start = static_cast<size_t>(timeSec * kSampleRate);
  const size_t len = static_cast<size_t>(0.08 * kSampleRate);
  unsigned int seed = static_cast<unsigned int>(start + 1337u);
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = i / kSampleRate;
    const double env = std::exp(-t * 35.0);
    seed = seed * 1664525u + 1013904223u;
    const double noise = (static_cast<double>(seed & 0xFFFFu) / 32768.0) - 1.0;
    const double tone = std::sin(2.0 * kPi * 220.0 * t) * 0.35 +
                        std::sin(2.0 * kPi * 1100.0 * t) * 0.35;
    pcm[start + i] += static_cast<float>(amp * env * (0.4 * noise + 0.6 * tone));
  }
}

void AddHat(std::vector<float>& pcm, double timeSec, float amp = 0.10f) {
  const size_t start = static_cast<size_t>(timeSec * kSampleRate);
  const size_t len = static_cast<size_t>(0.03 * kSampleRate);
  unsigned int seed = static_cast<unsigned int>(start + 42u);
  double prev = 0.0;
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = i / kSampleRate;
    seed = seed * 1664525u + 1013904223u;
    const double noise = (static_cast<double>(seed & 0xFFFFu) / 32768.0) - 1.0;
    const double hp = noise - prev;
    prev = noise;
    pcm[start + i] += static_cast<float>(amp * std::exp(-t * 80.0) * hp);
  }
}

void AddBass(std::vector<float>& pcm, double timeSec, float amp = 0.9f) {
  const size_t start = static_cast<size_t>(timeSec * kSampleRate);
  const size_t len = static_cast<size_t>(0.20 * kSampleRate);
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = i / kSampleRate;
    const double env = std::exp(-t * 10.0);
    const double wave = std::sin(2.0 * kPi * 82.4 * t) + 0.25 * std::sin(2.0 * kPi * 164.8 * t);
    pcm[start + i] += static_cast<float>(amp * env * wave);
  }
}

std::vector<float> Normalize(std::vector<float> pcm) {
  float peak = 0.f;
  for (float s : pcm) peak = std::max(peak, std::abs(s));
  if (peak > 0.95f) {
    const float gain = 0.95f / peak;
    for (float& s : pcm) s *= gain;
  }
  return pcm;
}

std::vector<float> SynthPattern(double bpm, int bars, const std::vector<int>& kicks,
                                const std::vector<int>& snares, const std::vector<int>& hats,
                                const std::vector<int>& basses, float snareAmp = 0.45f,
                                float hatAmp = 0.10f) {
  const double stepSec = (60.0 / bpm) / 4.0;
  const double duration = bars * 16 * stepSec;
  std::vector<float> pcm(static_cast<size_t>(duration * kSampleRate), 0.f);
  for (int b = 0; b < bars; ++b) {
    const double barStart = b * 16 * stepSec;
    for (int s : kicks) AddKick(pcm, barStart + s * stepSec, s == 0 ? 1.0f : 0.9f);
    for (int s : snares) AddSnare(pcm, barStart + s * stepSec, snareAmp);
    for (int s : hats) AddHat(pcm, barStart + s * stepSec, hatAmp);
    for (int s : basses) AddBass(pcm, barStart + s * stepSec, 0.9f);
  }
  return Normalize(std::move(pcm));
}

void PrintMetrics(const char* name, const bitchord::smart::AnalysisResult& r) {
  std::printf("%-24s bpm=%.1f conf=%.2f pulse=%.3f dembow=%.3f backbeat=%.3f offBass=%.3f downbeats=%zu\n",
              name, r.bpm, r.beat_confidence, r.pulse_regularity, r.dembow_syncopation,
              r.backbeat_strength, r.offbeat_bass_ratio, r.downbeats.size());
}

void Require(bool cond, const char* msg) {
  if (!cond) {
    std::fprintf(stderr, "FAIL: %s\n", msg);
    std::exit(1);
  }
}

}  // namespace

int main() {
  const auto reggaeton = bitchord::smart::AnalyzeAudio(
      SynthPattern(95.0, 24, {0, 4, 8, 12}, {3, 6, 11, 14}, {0, 2, 4, 6, 8, 10, 12, 14}, {}),
      kSampleRate, 0.0);
  const auto reggaetonShifted = bitchord::smart::AnalyzeAudio(
      SynthPattern(95.0, 24, {0, 4, 8, 12}, {7, 10, 15, 2}, {0, 2, 4, 6, 8, 10, 12, 14}, {}),
      kSampleRate, 0.0);
  const auto afrobeat = bitchord::smart::AnalyzeAudio(
      SynthPattern(106.0, 24, {0, 4, 8}, {3, 6, 11, 14}, {0, 2, 4, 6, 8, 10, 12, 14}, {}),
      kSampleRate, 0.0);
  const auto house = bitchord::smart::AnalyzeAudio(
      SynthPattern(126.0, 24, {0, 4, 8, 12}, {4, 12}, {2, 6, 10, 14}, {}),
      kSampleRate, 0.0);
  const auto salsa = bitchord::smart::AnalyzeAudio(
      SynthPattern(90.0, 24, {0, 8}, {4, 12}, {}, {6, 14}, 0.35f, 0.0f),
      kSampleRate, 0.0);

  PrintMetrics("reggaeton_dembow", reggaeton);
  PrintMetrics("reggaeton_beat2_shifted", reggaetonShifted);
  PrintMetrics("afrobeat", afrobeat);
  PrintMetrics("house_4on4", house);
  PrintMetrics("salsa_tumbao", salsa);

  for (const auto* r : {&reggaeton, &reggaetonShifted, &afrobeat, &house, &salsa}) {
    Require(r->beat_confidence >= 0.50, "beat_confidence should be >= 0.50");
    Require(r->pulse_regularity >= 0.0 && r->pulse_regularity <= 1.0, "pulse_regularity out of 0..1");
    Require(r->dembow_syncopation >= 0.0 && r->dembow_syncopation <= 1.0, "dembow_syncopation out of 0..1");
    Require(r->backbeat_strength >= 0.0 && r->backbeat_strength <= 1.0, "backbeat_strength out of 0..1");
    Require(r->offbeat_bass_ratio >= 0.0 && r->offbeat_bass_ratio <= 1.0, "offbeat_bass_ratio out of 0..1");
  }

  Require(reggaeton.bpm >= 92.0 && reggaeton.bpm <= 98.0, "reggaeton bpm should be in 92..98");
  Require(reggaeton.pulse_regularity >= 0.62, "reggaeton pulse_regularity should be >= 0.62");
  Require(reggaeton.dembow_syncopation >= 0.52, "reggaeton dembow_syncopation should be >= 0.52");
  Require(reggaeton.offbeat_bass_ratio < 0.45, "reggaeton offbeat_bass_ratio should be < 0.45");

  Require(reggaetonShifted.pulse_regularity >= 0.62, "reggaeton_beat2_shifted pulse_regularity should be >= 0.62");
  Require(reggaetonShifted.dembow_syncopation >= 0.52, "reggaeton_beat2_shifted dembow_syncopation should be >= 0.52");

  Require(afrobeat.bpm >= 102.0 && afrobeat.bpm <= 110.0, "afrobeat bpm should be in 102..110");
  Require(afrobeat.dembow_syncopation >= 0.52, "afrobeat dembow_syncopation should be >= 0.52");
  Require(afrobeat.pulse_regularity < 0.62, "afrobeat pulse_regularity should be < 0.62");

  Require(house.bpm >= 122.0 && house.bpm <= 130.0, "house bpm should be in 122..130");
  Require(house.pulse_regularity >= 0.65, "house pulse_regularity should be >= 0.65");
  Require(house.dembow_syncopation < 0.25, "house dembow_syncopation should be < 0.25");
  Require(house.backbeat_strength >= 0.45, "house backbeat_strength should be >= 0.45");

  Require(salsa.offbeat_bass_ratio >= 0.45, "salsa offbeat_bass_ratio should be >= 0.45");
  Require(salsa.dembow_syncopation < 0.52, "salsa dembow_syncopation should be < 0.52");

  std::printf("PASS groove_analysis_test\n");
  return 0;
}
