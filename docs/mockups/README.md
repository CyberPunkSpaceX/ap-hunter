# Guide mockups

The screenshots in `docs/images` are HTML mockups with sample data that match the app layout.
To regenerate them: copy `app/src/main/assets/logo.png` here, then run `python3 gen.py && mkdir -p out && node shot.js scan find channels health tools heatmap walk nettest throttling permission` (needs Playwright).
Real device screenshots can replace them any time using the same file names.
