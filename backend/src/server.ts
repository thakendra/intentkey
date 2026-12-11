import Anthropic from '@anthropic-ai/sdk';
import { createServer } from 'node:http';
import { consoleLogger, createApp } from './app.js';
import { loadConfig } from './config.js';
import { GeminiModel } from './gemini.js';
import { ClaudeModel, MockAssistModel, MockModel, type AssistModel, type TransformModel } from './model.js';
import { GooglePlayVerifier } from './playBilling.js';
import { MetricsStore } from './metrics.js';
import { MemoryStore } from './store.js';

const config = loadConfig();

const gemini = config.gemini
  ? new GeminiModel(config.gemini.apiKey, config.gemini.textModel, config.gemini.imageModel, config.modelTimeoutMs, fetch, config.gemini.reasoningModel, config.gemini.fallbackModel)
  : null;
const model: TransformModel =
  config.modelProvider === 'mock'
    ? new MockModel()
    : config.modelProvider === 'gemini'
      ? gemini!
      : new ClaudeModel(new Anthropic(), config.model, config.modelTimeoutMs);
// Smart Reply and images use Gemini whenever a Gemini key is configured.
const assist: AssistModel | undefined = config.modelProvider === 'mock' ? new MockAssistModel() : (gemini ?? undefined);
const verifier = config.googlePlay
  ? new GooglePlayVerifier(config.googlePlay.packageName, config.googlePlay.serviceAccountJson)
  : null;

// Product metrics persist across restarts so retention can be measured (content-free; see metrics.ts).
const metrics = new MetricsStore(config.installTokenSecret, config.prices, config.metricsFile);
const handler = createApp({ config, store: new MemoryStore(), model, assist, verifier, logger: consoleLogger, metrics });
const server = createServer((req, res) => {
  void handler(req, res);
});
server.requestTimeout = 30_000;
server.headersTimeout = 10_000;
// Keep idle connections longer than clients do (the app's pool drops them after 30 s), so a client
// never reuses a connection the server has just closed. headersTimeout must stay below this.
server.keepAliveTimeout = 65_000;

// HOST=127.0.0.1 keeps the API reachable only through the HTTPS proxy in front of it.
server.listen(config.port, process.env.HOST || undefined, () => {
  console.log(
    JSON.stringify({
      ts: new Date().toISOString(),
      level: 'info',
      message: 'intentkey-api listening',
      port: config.port,
      provider: config.modelProvider,
      model: config.modelProvider === 'mock' ? 'mock' : config.model,
      imageModel: config.gemini?.imageModel ?? null,
      billing: verifier ? 'google-play' : 'disabled',
      orgAdmin: config.adminBootstrapKey ? 'enabled' : 'disabled',
      metricsDashboard: config.metricsAdminKey ? 'enabled' : 'disabled',
      fallbackModel: config.gemini?.fallbackModel ?? null,
    }),
  );
});

for (const signal of ['SIGTERM', 'SIGINT'] as const) {
  process.on(signal, () => {
    metrics.flush();
    server.close(() => process.exit(0));
  });
}
