#include "analyzer/audio_analysis.h"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <vector>

namespace {

constexpr double kSampleRate = 11025.0;
constexpr double kPi = 3.14159265358979323846;

void AddKick(std::vector<float>& pcm, double time_sec, float gain = 0.9f) {
  const size_t start = static_cast<size_t>(time_sec * kSampleRate);
  const size_t len = static_cast<size_t>(0.12 * kSampleRate);
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = static_cast<double>(i) / kSampleRate;
    const double env = std::exp(-t * 28.0);
    const double freq = 55.0 + 75.0 * std::exp(-t * 35.0);
    pcm[start + i] += static_cast<float>(gain * env * std::sin(2.0 * kPi * freq * t));
  }
}

void AddSnare(std::vector<float>& pcm, double time_sec, float gain = 0.65f) {
  const size_t start = static_cast<size_t>(time_sec * kSampleRate);
  const size_t len = static_cast<size_t>(0.08 * kSampleRate);
  unsigned int seed = 0x12345678u + static_cast<unsigned int>(start);
  for (size_t i = 0; i < len && start + i < pcm.size(); ++i) {
    const double t = static_cast<double>(i) / kSampleRate;
    const double env = std::exp(-t * 45.0);
    seed = seed * 1664525u + 1013904223u;
    const double noise = (static_cast<double>(seed & 0xFFFFu) / 32768.0) - 1.0;
    const double tone = std::sin(2.0 * kPi * 1800.0 * t);
    pcm[start + i] += static_cast<float>(gain * env * (0.65 * noise + 0.35 * tone));
  }
}

std::vector<float> Normalize(std::vector<float> pcm) {
  float peak = 0.0f;
  for (float s : pcm) peak = std::max(peak, std::fabs(s));
  if (peak > 1.0f) {
    for (float& s : pcm) s /= peak;
  }
  return pcm;
}

void AssertProfileBounds(const bitchord::smart::TempoResult& tempo, const char* label) {
  if (tempo.rhythm_profile.size() != 16 || tempo.low_rhythm_profile.size() != 16) {
    std::fprintf(stderr, "%s: expected 16-step profiles, got %zu / %zu\n",
                 label, tempo.rhythm_profile.size(), tempo.low_rhythm_profile.size());
    std::abort();
  }
  for (int i = 0; i < 16; ++i) {
    const double f = tempo.rhythm_profile[i];
    const double l = tempo.low_rhythm_profile[i];
    if (!std::isfinite(f) || f < 0.0 || f > 1.0 ||
        !std::isfinite(l) || l < 0.0 || l > 1.0) {
      std::fprintf(stderr, "%s: out-of-bounds value at step %d: full=%f low=%f\n",
                   label, i, f, l);
      std::abort();
    }
  }
}

void TestFourOnFloor() {
  constexpr double bpm = 125.0;
  constexpr double duration = 20.0;
  constexpr double beat = 60.0 / bpm;
  std::vector<float> pcm(static_cast<size_t>(duration * kSampleRate), 0.0f);
  for (int b = 0; b * beat + 0.2 < duration; ++b) {
    AddKick(pcm, b * beat + 0.1, 0.95f);
  }
  const auto tempo = bitchord::smart::AnalyzeTempo(Normalize(std::move(pcm)), kSampleRate, duration, 0.0);
  AssertProfileBounds(tempo, "four_on_floor");
  const double q_low = (tempo.low_rhythm_profile[0] + tempo.low_rhythm_profile[4] +
                        tempo.low_rhythm_profile[8] + tempo.low_rhythm_profile[12]) * 0.25;
  assert(q_low > 0.65);
  std::printf("four_on_floor OK: bpm=%.2f q_low=%.3f\n", tempo.bpm, q_low);
}

void TestDembow() {
  constexpr double bpm = 96.0;
  constexpr double duration = 24.0;
  constexpr double beat = 60.0 / bpm;
  constexpr double step = beat * 0.25;
  std::vector<float> pcm(static_cast<size_t>(duration * kSampleRate), 0.0f);
  for (int bar = 0; bar * beat * 4 + 0.2 < duration; ++bar) {
    const double base = bar * beat * 4 + 0.1;
    for (int q = 0; q < 4; ++q) AddKick(pcm, base + q * beat, 0.9f);
    for (int s : {3, 6, 11, 14}) AddSnare(pcm, base + s * step, 0.7f);
  }
  const auto tempo = bitchord::smart::AnalyzeTempo(Normalize(std::move(pcm)), kSampleRate, duration, 0.0);
  AssertProfileBounds(tempo, "dembow");
  const double snare_mean = (tempo.rhythm_profile[3] + tempo.rhythm_profile[6] +
                             tempo.rhythm_profile[11] + tempo.rhythm_profile[14]) * 0.25;
  const double low_q = (tempo.low_rhythm_profile[0] + tempo.low_rhythm_profile[4] +
                        tempo.low_rhythm_profile[8] + tempo.low_rhythm_profile[12]) * 0.25;
  assert(snare_mean > 0.35);
  assert(low_q > 0.55);
  std::printf("dembow OK: bpm=%.2f snare_mean=%.3f low_q=%.3f\n", tempo.bpm, snare_mean, low_q);
}

void TestHalftime() {
  constexpr double bpm = 90.0;
  constexpr double duration = 24.0;
  constexpr double beat = 60.0 / bpm;
  std::vector<float> pcm(static_cast<size_t>(duration * kSampleRate), 0.0f);
  for (int bar = 0; bar * beat * 4 + 0.2 < duration; ++bar) {
    const double base = bar * beat * 4 + 0.1;
    AddKick(pcm, base, 0.95f);
    AddSnare(pcm, base + 2.0 * beat, 0.8f);
  }
  const auto tempo = bitchord::smart::AnalyzeTempo(Normalize(std::move(pcm)), kSampleRate, duration, 0.0);
  AssertProfileBounds(tempo, "halftime");
  std::printf("halftime OK: bpm=%.2f step0=%.3f step8=%.3f\n",
              tempo.bpm, tempo.rhythm_profile[0], tempo.rhythm_profile[8]);
}

}  // namespace

int main() {
  TestFourOnFloor();
  TestDembow();
  TestHalftime();
  std::puts("tempo_rhythm_test PASSED");
  return 0;
}
