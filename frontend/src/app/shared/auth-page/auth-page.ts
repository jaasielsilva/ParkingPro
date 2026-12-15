import { Component, input } from '@angular/core';
import { APP_CONFIG } from '../../core/config/app-config';

/**
 * Moldura padrao das telas publicas de autenticacao (login, cadastro, recuperacao de senha...).
 * Layout dividido: 70% com a marca (esquerda) e 30% com o formulario (direita).
 * Abaixo de 900px a marca some e o formulario ocupa a tela toda.
 */
@Component({
  selector: 'app-auth-page',
  template: `
    <main class="auth">
      <section class="auth__visual" aria-hidden="true">
        <img class="auth__brand" src="brand/logo.svg" alt="" />
        <p class="auth__brand-name">{{ appName }}</p>
        <p class="auth__tagline">Gestão inteligente de estacionamentos</p>
      </section>

      <section class="auth__panel">
        <div class="auth__box">
          <div class="auth__logo">
            <img class="auth__logo-mark" src="brand/logo.svg" alt="" />
            <h1 class="auth__title">{{ appName }}</h1>
          </div>
          <p class="auth__subtitle">{{ subtitle() }}</p>
          <div class="auth__content">
            <ng-content />
          </div>
        </div>
      </section>
    </main>
  `,
  styles: `
    /* Visual escuro herdado do login do SaaS Monitor. Os tokens abaixo recolorem os
       componentes Material apenas dentro das telas de autenticacao. */
    .auth {
      --auth-bg: #0b111b;
      --auth-card: #151c2c;
      --auth-border: #1e2a3a;
      --auth-text: #f1f5f9;
      --auth-muted: #64748b;
      --auth-accent: #3b82f6;

      color-scheme: dark;
      font-family: Inter, Roboto, sans-serif;
      --mat-sys-surface: var(--auth-card);
      --mat-sys-on-surface: var(--auth-text);
      --mat-sys-on-surface-variant: #94a3b8;
      --mat-sys-outline: var(--auth-border);
      --mat-sys-outline-variant: var(--auth-border);
      --mat-sys-primary: var(--auth-accent);
      --mat-sys-on-primary: #ffffff;
      --mat-sys-error-container: rgba(239, 68, 68, 0.12);
      --mat-sys-on-error-container: #f87171;
      --mat-sys-tertiary-container: rgba(34, 197, 94, 0.12);
      --mat-sys-on-tertiary-container: #4ade80;

      --mat-button-filled-container-height: 40px;
      --mat-button-filled-container-shape: 6px;
      --mat-button-filled-container-color: #3b82f6;
      --mat-button-filled-label-text-color: #ffffff;
      --mat-button-filled-label-text-font: Inter, Roboto, sans-serif;
      --mat-button-filled-label-text-size: 13px;
      --mat-button-filled-label-text-weight: 600;

      min-height: 100dvh;
      display: grid;
      grid-template-columns: 70fr 30fr;
      background: var(--auth-bg);
      color: var(--auth-text);
    }
    .auth__visual {
      display: flex;
      flex-direction: column;
      justify-content: center;
      align-items: center;
      padding: 32px;
      background: #f3f4f6;
    }
    .auth__brand {
      width: auto;
      height: min(52dvh, 440px);
    }
    .auth__brand-name {
      margin: 28px 0 0;
      font-size: 40px;
      line-height: 1.2;
      font-weight: 700;
      color: #3f4043;
    }
    .auth__tagline {
      margin: 14px 0 0;
      font-size: 16px;
      color: #6d6e70;
      text-align: center;
    }
    .auth__panel {
      display: flex;
      justify-content: center;
      align-items: center;
      padding: 32px 28px;
      min-width: 0;
      background: var(--auth-card);
    }
    .auth__box {
      width: 100%;
      max-width: 360px;
    }
    .auth__logo-mark {
      width: auto;
      height: 40px;
    }
    .auth__logo {
      display: flex;
      align-items: center;
      gap: 10px;
      margin-bottom: 6px;
    }
    .auth__title {
      margin: 0;
      font-size: 18px;
      font-weight: 700;
      color: var(--auth-text);
    }
    .auth__content ::ng-deep .form-stack {
      margin-top: 0;
    }
    .auth__subtitle {
      margin: 0 0 20px;
      font-size: 12px;
      color: var(--auth-muted);
    }
    @media (max-width: 899.98px) {
      .auth {
        grid-template-columns: 1fr;
      }
      .auth__visual {
        display: none;
      }
    }
  `,
})
export class AuthPage {
  readonly subtitle = input.required<string>();
  protected readonly appName = APP_CONFIG.name;
}
