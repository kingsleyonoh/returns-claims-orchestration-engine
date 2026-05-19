# Design Notes — Returns & Claims Orchestration Engine

## Visual language
- Dark operations-console theme with slate surfaces and cyan action accents.
- Cards use `rce-card` for consistent radius, border, and shadow.
- Forms use high-contrast labels, visible focus rings, and full-width mobile controls.

## Interaction standards
- Server-rendered Thymeleaf forms remain usable without JavaScript.
- Required fields use native controls and server-side validation errors.
- Responsive layouts collapse to one column on mobile and use two columns on wider screens.

## Accessibility checklist
- Pages include semantic headings and a global skip link from the base layout.
- Inputs are wrapped by visible labels.
- Focus states use cyan rings against the dark background.
