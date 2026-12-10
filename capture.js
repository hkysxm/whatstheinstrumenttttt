// Batch signed PCM samples to keep messaging off the per-frame hot path.
class MonoCapture extends AudioWorkletProcessor {
  constructor() {
    super();
    this.samples = new Int16Array(8192);
    this.used = 0;
    this.active = true;
    this.port.onmessage = () => {
      this.active = false;
      if (this.used) this.port.postMessage(this.samples.slice(0, this.used));
      this.port.postMessage('done');
    };
  }
  process(inputs) {
    if (!this.active) return false;
    for (const value of inputs[0][0] || []) {
      const sample = Math.max(-1, Math.min(1, value));
      this.samples[this.used++] = Math.round(sample * (sample < 0 ? 32768 : 32767));
      if (this.used === this.samples.length) {
        this.port.postMessage(this.samples, [this.samples.buffer]);
        this.samples = new Int16Array(8192);
        this.used = 0;
      }
    }
    return true;
  }
}
registerProcessor('mono-capture', MonoCapture);
