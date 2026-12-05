// Opens web/index.html (served by run.sh) in Playwright's Chromium and prints what it found.
const { chromium } = require('playwright');
(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.goto(process.argv[2] || 'http://127.0.0.1:18991/index.html');
  console.log("Chromium " + browser.version());
  for (const line of await page.evaluate(() => window.results)) console.log("  " + line);
  await browser.close();
})();
