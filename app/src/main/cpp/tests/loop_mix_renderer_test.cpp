#include "loopmix/loop_mix_renderer.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <vector>

namespace {

constexpr int kSampleRate = 44100;
constexpr double kPi = 3.14159265358979323846;

void Require(bool cond, const char* msg) {
  if (!cond) {
    std::fprintf(stderr, "FAIL: %s\n", msg);
    std::exit(1);
  }
}

void FillStereoTone(std::vector<float>& left, std::vector<float>& right, int frames,
                    double freqL, double freqR, double amp = 0.4) {
  left.resize(frames);
  right.resize(frames);
  for (int i = 0; i < frames; ++i) {
    left[i] = static_cast<float>(amp * std::sin(2.0 * kPi * freqL * i / kSampleRate));
    right[i] = static_cast<float>(amp * std::sin(2.0 * kPi * freqR * i / kSampleRate));
  }
}

void TestTempoRampAndFadeOut() {
  using namespace bitchord::loopmix;
  Renderer renderer(kSampleRate);
  const int regionFrames = kSampleRate * 14;

  auto& out = renderer.deck(0);
  FillStereoTone(out.left, out.right, regionFrames, 110.0, 220.0, 0.35);
  out.regionStart = 0.0;
  out.loopStart = kSampleRate;
  out.loopEnd = kSampleRate * 3;
  out.releaseAt = 1e18;
  out.runOn = false;
  out.stopAt = 6.0;
  out.preroll = 0.3;
  out.level = 1.0f;
  out.knotTimes = {0.0, kSampleRate * 3.0, kSampleRate * 5.5};
  out.knotPositions = {double(out.loopStart), double(out.loopStart + kSampleRate * 3.0),
                       double(out.loopStart + kSampleRate * 6.0)};
  out.gain.times = {-0.025, 0.0, 4.0, 5.5};
  out.gain.values = {0.f, 1.f, 0.8f, 0.f};

  auto& inn = renderer.deck(1);
  FillStereoTone(inn.left, inn.right, regionFrames, 330.0, 440.0, 0.35);
  inn.regionStart = 0.0;
  inn.loopStart = kSampleRate;
  inn.loopEnd = kSampleRate * 3;
  inn.releaseAt = double(inn.loopStart + kSampleRate * 6.0);
  inn.runOn = true;
  inn.stopAt = 8.0;
  inn.preroll = 0.3;
  inn.level = 1.0f;
  inn.knotTimes = {0.0, kSampleRate * 3.0, kSampleRate * 5.5};
  inn.knotPositions = {double(inn.loopStart), double(inn.loopStart + kSampleRate * 3.0),
                       double(inn.loopStart + kSampleRate * 6.0)};
  inn.gain.times = {0.0, 2.0, 4.0};
  inn.gain.values = {0.f, 0.6f, 1.f};

  renderer.prepare();
  renderer.deck(1).fadeOutAt.store(renderer.deck(1).releasedPositionOf(3.5, kSampleRate));

  const int64_t start = renderer.firstFrame();
  const int64_t end = kSampleRate * 7;
  constexpr int kBlock = 512;
  std::vector<float> buf(kBlock * 2);

  double midEnergy = 0.0;
  double tailEnergy = 0.0;
  for (int64_t f = start; f < end; f += kBlock) {
    renderer.render(f, buf.data(), kBlock);
    for (int i = 0; i < kBlock * 2; ++i) {
      Require(std::isfinite(buf[i]), "TEMPO_RAMP output sample must be finite");
    }
    if (f >= kSampleRate * 2 && f < kSampleRate * 3) {
      for (float s : buf) midEnergy += s * s;
    }
    if (f >= kSampleRate * 6 + kSampleRate / 2) {
      for (float s : buf) tailEnergy += s * s;
    }
  }
  Require(midEnergy > 1.0, "TEMPO_RAMP mid mix should have non-zero energy");
  Require(tailEnergy < 1e-4, "TEMPO_RAMP should fade cleanly to silence after setFadeOut");
  std::printf("PASS TestTempoRampAndFadeOut (midEnergy=%.2f tailEnergy=%.6f)\n", midEnergy, tailEnergy);
}

void TestSampleBuildupSlicesAndDrop() {
  using namespace bitchord::loopmix;
  Renderer renderer(kSampleRate);
  constexpr double kOutBpm = 100.0;
  constexpr double kInBpm = 128.0;
  constexpr double kOutBeatSec = 60.0 / kOutBpm;
  const int64_t beatFrames = int64_t(std::llround(kOutBeatSec * kSampleRate));
  const int64_t regionFrames = kSampleRate * 16;

  // Outgoing: steady bass + mid harmonic (so HPF sweep visibly attenuates low-end).
  auto& out = renderer.deck(0);
  out.left.resize(regionFrames);
  out.right.resize(regionFrames);
  for (int64_t i = 0; i < regionFrames; ++i) {
    const double t = double(i) / kSampleRate;
    const float bass = static_cast<float>(0.35 * std::sin(2.0 * kPi * 70.0 * t));
    const float top = static_cast<float>(0.15 * std::sin(2.0 * kPi * 1200.0 * t));
    out.left[i] = bass + top;
    out.right[i] = bass - top;
  }
  const int64_t loopStart = kSampleRate;
  out.regionStart = 0.0;
  out.loopStart = loopStart;
  out.loopEnd = loopStart + beatFrames * 4;
  out.releaseAt = 1e18;
  out.runOn = false;
  out.stopAt = 16.0 * kOutBeatSec + 0.05;
  out.preroll = 0.3;
  out.level = 1.0f;

  // 4 -> 2 -> 1 -> 1/2 beat slices over 15.5 beats + 0.5-beat breath.
  out.slices = {
      {loopStart, loopStart + beatFrames * 4, loopStart, beatFrames * 4},
      {loopStart + beatFrames * 4, loopStart + beatFrames * 8, loopStart, beatFrames * 2},
      {loopStart + beatFrames * 8, loopStart + beatFrames * 12, loopStart, beatFrames},
      {loopStart + beatFrames * 12, loopStart + beatFrames * 15 + beatFrames / 2, loopStart, beatFrames / 2},
  };
  for (int k = 0; k <= 16; ++k) {
    out.knotTimes.push_back(double(k * beatFrames));
    out.knotPositions.push_back(double(loopStart + k * beatFrames));
  }
  const double enterEnd = 4.0 * kOutBeatSec;
  const double releaseAt = 16.0 * kOutBeatSec;
  const double cutStart = 15.5 * kOutBeatSec;
  out.gain.times = {-0.025, 0.0, cutStart, releaseAt};
  out.gain.values = {0.f, 1.f, 0.92f, 0.f};
  out.lowDb.times = {enterEnd, cutStart};
  out.lowDb.values = {0.f, -18.f};
  out.highPassHz.times = {enterEnd, cutStart};
  out.highPassHz.values = {20.f, 1600.f};
  out.highPassHz.exponential = true;

  // Incoming: clean high-amplitude tone dropping right at releaseAt.
  auto& inn = renderer.deck(1);
  FillStereoTone(inn.left, inn.right, regionFrames, 260.0, 520.0, 0.4);
  inn.regionStart = 0.0;
  inn.loopStart = 0;
  inn.loopEnd = 0;
  inn.releaseAt = 0.0;
  inn.runOn = true;
  const double inBeatSec = 60.0 / kInBpm;
  const double elementAt = releaseAt + 8.0 * inBeatSec;
  inn.stopAt = elementAt + 1.0;
  inn.preroll = 0.3;
  inn.level = 1.0f;
  inn.knotTimes = {releaseAt * kSampleRate, elementAt * kSampleRate};
  inn.knotPositions = {double(kSampleRate), double(kSampleRate) + (elementAt - releaseAt) * kSampleRate};
  inn.gain.times = {releaseAt - 0.01, releaseAt - 0.004, releaseAt};
  inn.gain.values = {0.f, 0.f, 1.f};

  // Verify 3 ms micro-crossfade bounds direct seam delta.
  float sBeforeL = 0.f, sBeforeR = 0.f, sAtL = 0.f, sAtR = 0.f;
  out.readSample(loopStart + beatFrames * 12 + beatFrames / 2 - 1, kSampleRate, sBeforeL, sBeforeR);
  out.readSample(loopStart + beatFrames * 12 + beatFrames / 2, kSampleRate, sAtL, sAtR);
  const float seamDelta = std::max(std::abs(sAtL - sBeforeL), std::abs(sAtR - sBeforeR));
  Require(seamDelta < 0.35f, "Slice seam micro-crossfade should avoid harsh discontinuity");

  renderer.prepare();
  const int64_t start = renderer.firstFrame();
  const int64_t end = int64_t((releaseAt + 1.5) * kSampleRate);
  constexpr int kBlock = 512;
  std::vector<float> buf(kBlock * 2);

  double earlyRms = 0.0, sweptRms = 0.0, dropRms = 0.0;
  int earlyN = 0, sweptN = 0, dropN = 0;
  for (int64_t f = start; f < end; f += kBlock) {
    renderer.render(f, buf.data(), kBlock);
    const double tSec = double(f) / kSampleRate;
    for (int i = 0; i < kBlock * 2; ++i) {
      Require(std::isfinite(buf[i]), "SAMPLE_BUILDUP output sample must be finite");
    }
    if (tSec >= 0.2 && tSec < enterEnd - 0.2) {
      for (float s : buf) { earlyRms += s * s; ++earlyN; }
    } else if (tSec >= cutStart - 0.9 && tSec < cutStart - 0.2) {
      for (float s : buf) { sweptRms += s * s; ++sweptN; }
    } else if (tSec >= releaseAt + 0.2 && tSec < releaseAt + 1.0) {
      for (float s : buf) { dropRms += s * s; ++dropN; }
    }
  }
  earlyRms = std::sqrt(earlyRms / std::max(1, earlyN));
  sweptRms = std::sqrt(sweptRms / std::max(1, sweptN));
  dropRms = std::sqrt(dropRms / std::max(1, dropN));
  Require(earlyRms > 0.1, "Early sample build-up should be audible");
  Require(sweptRms < earlyRms * 0.75, "HPF + bass cut sweep should attenuate outgoing energy");
  Require(dropRms > 0.1, "Incoming drop deck should be audible right after releaseAt");
  std::printf(
      "PASS TestSampleBuildupSlicesAndDrop (seamDelta=%.4f earlyRms=%.4f sweptRms=%.4f dropRms=%.4f)\n",
      seamDelta, earlyRms, sweptRms, dropRms);
}

}  // namespace

int main() {
  TestTempoRampAndFadeOut();
  TestSampleBuildupSlicesAndDrop();
  return 0;
}
