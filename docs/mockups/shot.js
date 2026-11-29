const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 372, height: 792 }, deviceScaleFactor: 2 });
  for (const n of process.argv.slice(2)) {
    await p.goto('file://' + __dirname + '/' + n + '.html');
    await p.waitForTimeout(200);
    await p.locator('.phone').screenshot({ path: 'out/' + n + '.png', omitBackground: true });
  }
  await b.close();
})();
