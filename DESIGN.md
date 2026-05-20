# Design Notes — Returns & Claims Orchestration Engine

## Visual System
- Dark operations-console theme with slate surfaces and cyan action accents.
- Cards use `rce-card` for consistent radius, border, and shadow.
- Forms use high-contrast labels, visible focus rings, and full-width mobile controls.
- Claim Detail follows the visual-system contract with a prominent summary card, secondary classification panel, and full-width activity timeline.

## Interaction standards
- Server-rendered Thymeleaf forms remain usable without JavaScript.
- Claims Queue triage rows remain links without JavaScript; Alpine enhances them with / to focus filters, arrow keys to move rows, Enter to open, and s to save the current filter to localStorage.
- Required fields use native controls and server-side validation errors.
- Responsive layouts collapse to one column on mobile and use horizontal overflow for dense tables.
- Claim Detail uses a primary summary card, secondary classification panel, and full-width combined timeline so agents can scan status, tags, and activity without losing context.

## Accessibility checklist
- Pages include semantic headings and a global skip link from the base layout.
- Inputs are wrapped by visible labels.
- Focus states use cyan rings against the dark background.
