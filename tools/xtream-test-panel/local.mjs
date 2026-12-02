// Runs worker.js on this computer with Node 18 or later, nothing to install, to try the test panel
// before deploying it:
//
//   node tools/xtream-test-panel/local.mjs [port] [user] [password]
//
// (8080, "tester", "tester" by default). From the Android emulator this computer is 10.0.2.2; a phone
// on the same Wi-Fi uses this computer's address, if its firewall lets the port through.
import http from "node:http";
import worker from "./worker.js";

const [port = "8080", user = "tester", password = "tester"] = process.argv.slice(2);
const env = { XTREAM_USER: user, XTREAM_PASSWORD: password };

http.createServer(async (req, res) => {
  const url = `http://${req.headers.host || `localhost:${port}`}${req.url}`;
  const response = await worker.fetch(new Request(url, { method: req.method, headers: req.headers }), env);
  res.writeHead(response.status, Object.fromEntries(response.headers));
  res.end(req.method === "HEAD" ? undefined : Buffer.from(await response.arrayBuffer()));
  // The log leaves the password out, as a real panel's should.
  console.log(response.status, req.method, req.url.replace(/(password=)[^&]*/, "$1***").replace(/^(\/(?:live|movie|series)\/[^/]+\/)[^/]+/, "$1***"));
}).listen(Number(port), () => console.log(`Test panel on http://localhost:${port}/ (user ${user})`));
