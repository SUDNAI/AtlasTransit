# AtlasTransit Web

Use Node.js 24.15+ (24.x) and npm. Run in this directory.

```sh
npm ci
npm run dev
```

Open http://127.0.0.1:5173. Development defaults to mock. For a standalone Spring Boot API on port 8080, run `VITE_API_MODE=real npm run dev`. Vite proxies /api to 127.0.0.1:8080. The browser session's API mode selection overrides the build default. For the isolated Compose demo use [the root guide](../README.md) and its Nginx endpoint.

`VITE_API_MODE=real npm run build` checks TypeScript and builds production assets. Serve the .mjs map worker as JavaScript. External map tiles and fonts need network access. The demo provides historical AIS observations and calibrated land traffic.

Run `npm run check:tests` and `npm test` for local TypeScript, domain and component checks. See [browser acceptance](../docs/CI.md) before running `npm run test:e2e` against the dedicated seed stack.
