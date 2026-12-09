# HuntArts — Official Website

**HuntArts** is a Uganda-based creative and technology brand. This repository contains the public multi-page website for the HuntArts 2.0 identity.

- Live website: https://builds-xi.vercel.app
- Source repository: https://github.com/claudeamutuhaire-cpu/Builds
- Brand line: **HUNT. CREATE. EVOLVE.**
- Official mark: `assets/huntarts-wolf-logo.jpg`

## Website pages

| Page | Purpose |
|---|---|
| `index.html` | Main HuntArts 2.0 landing page and five divisions |
| `about.html` | Brand story, mission and vision |
| `services.html` | Services overview |
| `portfolio.html` | Selected visual work and examples |
| `pricing.html` | Service packages and enquiry route |
| `contact.html` | Contact form with WhatsApp handoff |
| `free-edits.html` | Free sample-edit request information and WhatsApp handoff |
| `privacy.html`, `terms.html`, `cookies.html`, `refund.html` | Website policy pages |

## HuntArts divisions

1. HuntArts Studio
2. HuntArts Labs
3. HuntArts Academy
4. HuntArts Works
5. HuntArts Connect

The homepage links to the current service endpoints:
- Academy: https://acadex-9p9d.onrender.com
- HuntAI: https://huntai-bihk.onrender.com

These links are configured in the website. Their live application health and production configuration must be checked in their hosting dashboards; a successful website deployment does not prove that the external services are healthy.

## Contact

- WhatsApp: +256 754 595 667
- Email: claudeamutuhaire@gmail.com

The contact and sample-edit forms hand the prepared enquiry to WhatsApp. They do not currently save submissions to a HuntArts-owned database or create user accounts.

## Deploy

The site is a static HTML website and can be deployed through Vercel:

1. Import this repository into Vercel.
2. Use the repository root as the project root.
3. No build command is required; serve the static files.
4. Deploy the `main` branch.
5. Add a custom domain in Vercel only after the domain has been registered and its DNS records are configured.

The current public URL is the Vercel subdomain above. A custom `.com`, `.org`, or `.ug` domain is not included or claimed by this repository.

## Launch checks

Before announcing the platform as fully operational:

- Open every page on a phone and desktop browser.
- Submit the contact and sample-edit forms and confirm the WhatsApp handoff.
- Confirm Academy and HuntAI load and complete their core flows.
- Confirm the Academy production environment has the required database and authentication variables configured. Never publish or share secret values.
- Confirm HuntAI's server-side API key is configured in its hosting environment; never place it in browser code.
- Review the privacy, terms, cookie and refund policies for accuracy before accepting customers.
- Configure a registered custom domain if one is acquired.

## Brand and assets

Keep the official wolf logo unchanged. Its master website asset is `assets/huntarts-wolf-logo.jpg`. Do not substitute an unrelated image or redesign the mark without approval.

---

© 2026 HuntArts. Built in Uganda.
