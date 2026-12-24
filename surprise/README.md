# HuntArts — The Surprise Project

Official HuntArts product. The first campaign is Christmas 2026; the underlying card engine is intended to support birthdays, graduations, celebrations and other occasions.

## Current branch

`feature/surprise-platform`

## Current implementation

- `index.html` is a mobile-first, static card-studio prototype.
- The preview updates live as the creator edits names and message.
- Three visual themes and two typography choices are available.
- The official HuntArts wolf mark is reused from `../assets/huntarts-wolf-logo.jpg`.
- No card is published, persisted, or shared yet. The publish action explicitly explains that backend publishing is not connected.

## Why publishing is not wired yet

The database provider is still being selected. Do not put database credentials in browser code or ship a fake share link. Once a provider is chosen, implement a server-side API and connect the studio to it.

## Required first API contract

### Create a card

`POST /api/surprises`

Request JSON:
- `senderName` (string, max 40)
- `recipientName` (string, max 40)
- `message` (string, max 360)
- `occasion` (allowlisted string, initially `christmas`)
- `theme` (allowlisted string: `gold`, `cream`, `night`)
- `font` (allowlisted string: `classic`, `modern`)

Success response:
- `id` (cryptographically random, unguessable public identifier)
- `url` (canonical public card URL)

### Read a card

`GET /api/surprises/:id`

Return only the fields required to render the public card. Deleted, expired (if expiry is enabled), and unknown cards should return a consistent not-found response.

### Delete a card

A deletion capability must be generated at creation and shown once to the creator. Store only a hash of that capability. Never expose it in the public card URL or public read response.

## Security and privacy requirements

- Validate and length-limit every field server-side.
- Use an allowlist for occasion, theme and font values.
- Generate public IDs with a cryptographically secure random generator.
- Apply rate limits to creation and deletion endpoints.
- Keep database service credentials server-side only.
- Configure database access so anonymous visitors cannot enumerate or directly mutate card records.
- Do not collect contact lists or send WhatsApp messages automatically. Sharing must be initiated by the creator.
- Provide a clear report/contact route and a deletion process.
- Avoid storing recipient phone numbers or other unnecessary personal information.

## Next implementation milestone

1. Confirm the database provider and deployment environment.
2. Add database schema and server-side API.
3. Connect the studio publish flow.
4. Build the public surprise-opening page at `/s/:id`.
5. Add dynamic Open Graph metadata so WhatsApp can show a useful card preview.
6. Test the complete create → publish → share → open → create-another journey on mobile devices.

## Deployment

The parent repository is a static Vercel website. The prototype is available under `/surprise/` in branch preview deployments. Production deployment requires merging the branch after review.
