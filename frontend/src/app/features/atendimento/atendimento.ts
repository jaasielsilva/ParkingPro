import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, DestroyRef, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { Subject, debounceTime } from 'rxjs';
import { formatarDocumento, formatarTelefone, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import {
  ConversaResumo,
  DetalheConversa,
  FiltroConversas,
  ListaConversas,
  MensagemConversa,
  PedidoConversa,
  SituacaoConversa,
} from '../../core/api/parking.models';
import { AuthService } from '../../core/auth/auth.service';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from '../../shared/feedback/feedback';
import { PageHeader } from '../../shared/page-header/page-header';

/** Intervalo da atualizacao automatica (lista e conversa aberta). */
const ATUALIZAR_MS = 5000;

type ItemDoFio = { tipo: 'dia'; rotulo: string } | { tipo: 'msg'; m: MensagemConversa };

interface Trecho {
  texto: string;
  negrito: boolean;
}

/**
 * Caixa de conversas do WhatsApp: lista de contatos (clientes) a esquerda, conversa no centro e dados do cliente a direita.
 * A equipe assume a conversa (o assistente se cala), responde e finaliza (o contato volta ao assistente se escrever de novo).
 * As telas so refletem: quem pode assumir/responder e decidido pelo servidor.
 */
@Component({
  selector: 'app-atendimento',
  imports: [DatePipe, CurrencyPipe, RouterLink, MatIconModule, PageHeader, Feedback],
  templateUrl: './atendimento.html',
  styleUrl: './atendimento.scss',
})
export class Atendimento implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly auth = inject(AuthService);
  private readonly feedback = inject(FeedbackService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly isAdmin = this.auth.isAdmin;
  protected readonly isGestao = this.auth.isGestao;
  protected readonly formatarTelefone = formatarTelefone;
  protected readonly formatarDocumento = formatarDocumento;

  protected readonly filtro = signal<FiltroConversas>('TODAS');
  protected readonly busca = signal('');
  protected readonly lista = signal<ListaConversas | null>(null);
  protected readonly selecionadaId = signal<number | null>(null);
  protected readonly detalhe = signal<DetalheConversa | null>(null);
  protected readonly mensagens = signal<MensagemConversa[]>([]);
  protected readonly texto = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal('');

  private readonly fio = viewChild<ElementRef<HTMLElement>>('fio');
  private readonly buscaDigitada = new Subject<void>();

  protected readonly abas = computed(() => {
    const c = this.lista()?.contagens;
    return [
      { id: 'TODAS' as FiltroConversas, rotulo: 'Todas', total: c?.todas ?? 0 },
      { id: 'NAO_LIDAS' as FiltroConversas, rotulo: 'Não lidas', total: c?.naoLidas ?? 0 },
      { id: 'EM_ATENDIMENTO' as FiltroConversas, rotulo: 'Em atendimento', total: c?.emAtendimento ?? 0 },
      { id: 'FINALIZADAS' as FiltroConversas, rotulo: 'Finalizadas', total: c?.finalizadas ?? 0 },
    ];
  });

  protected readonly conversa = computed(() => this.detalhe()?.conversa ?? null);
  /** A conversa esta com o usuario logado. */
  protected readonly minha = computed(() => {
    const c = this.conversa();
    return c?.situacao === 'EM_ATENDIMENTO' && c.atendenteId === this.auth.user()?.id;
  });
  protected readonly podeResponder = computed(
    () => this.conversa()?.situacao === 'EM_ATENDIMENTO' && (this.minha() || this.isAdmin()),
  );
  protected readonly legendaConversa = computed(() => {
    const c = this.conversa();
    if (!c) return '';
    const quem = this.detalhe()?.cliente ? 'Cliente' : 'Contato novo';
    switch (c.situacao) {
      case 'EM_ATENDIMENTO':
        return `${quem} • com ${this.minha() ? 'você' : (c.atendenteNome ?? 'a equipe')}`;
      case 'FINALIZADA':
        return `${quem} • finalizada`;
      default:
        return `${quem} • com o assistente`;
    }
  });

  /** Mensagens com separador de dia ("Hoje, 18 de dezembro de 2026"). */
  protected readonly itensDoFio = computed<ItemDoFio[]>(() => {
    const itens: ItemDoFio[] = [];
    let dia = '';
    for (const m of this.mensagens()) {
      const d = new Date(m.criadoEm);
      const chave = d.toDateString();
      if (chave !== dia) {
        dia = chave;
        const extenso = d.toLocaleDateString('pt-BR', { day: 'numeric', month: 'long', year: 'numeric' });
        itens.push({ tipo: 'dia', rotulo: chave === new Date().toDateString() ? `Hoje, ${extenso}` : extenso });
      }
      itens.push({ tipo: 'msg', m });
    }
    return itens;
  });

  ngOnInit(): void {
    this.carregarLista();
    this.buscaDigitada
      .pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.carregarLista());
    const timer = setInterval(() => {
      if (!document.hidden) this.atualizar();
    }, ATUALIZAR_MS);
    this.destroyRef.onDestroy(() => clearInterval(timer));
  }

  // ---------- lista ----------

  protected filtrar(f: FiltroConversas): void {
    this.filtro.set(f);
    this.carregarLista();
  }

  protected buscar(valor: string): void {
    this.busca.set(valor.trim());
    this.buscaDigitada.next();
  }

  protected selecionar(c: ConversaResumo): void {
    this.selecionadaId.set(c.id);
    this.detalhe.set(null);
    this.mensagens.set([]);
    this.texto.set('');
    this.api.conversa(c.id).subscribe({
      next: (d) => this.aoMudar(c.id, () => this.detalhe.set(d)),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
    this.api.mensagensConversa(c.id).subscribe({
      next: (ms) =>
        this.aoMudar(c.id, () => {
          this.mensagens.set(ms);
          this.rolarParaFim();
        }),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
    if (c.naoLidas > 0) this.marcarLida(c.id);
  }

  /** Volta para a lista (telas estreitas mostram uma coluna de cada vez). */
  protected voltar(): void {
    this.selecionadaId.set(null);
  }

  // ---------- acoes ----------

  protected assumir(): void {
    const id = this.selecionadaId();
    if (id == null) return;
    this.erro.set('');
    this.api.assumirConversa(id).subscribe({
      next: () => {
        this.recarregarDetalhe(id);
        this.carregarLista();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected async finalizar(): Promise<void> {
    const id = this.selecionadaId();
    if (id == null) return;
    const ok = await this.feedback.confirmar({
      titulo: 'Finalizar o atendimento?',
      mensagem: 'O contato recebe um aviso de encerramento e volta ao assistente se escrever de novo.',
      confirmar: 'Finalizar',
    });
    if (!ok) return;
    this.erro.set('');
    this.api.finalizarConversa(id).subscribe({
      next: () => {
        this.recarregarDetalhe(id);
        this.atualizarMensagens(id);
        this.carregarLista();
        void this.feedback.sucesso('Atendimento finalizado');
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected enviar(): void {
    const id = this.selecionadaId();
    const texto = this.texto().trim();
    if (id == null || !texto || this.enviando() || !this.podeResponder()) return;
    this.enviando.set(true);
    this.erro.set('');
    this.api.responderConversa(id, texto).subscribe({
      next: (m) => {
        this.enviando.set(false);
        this.texto.set('');
        this.aoMudar(id, () => {
          this.acrescentar([m]);
          this.rolarParaFim();
        });
        this.carregarLista();
      },
      error: (e) => {
        this.enviando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  /** Enter envia; Shift+Enter quebra a linha. */
  protected aoTeclar(ev: KeyboardEvent): void {
    if (ev.key === 'Enter' && !ev.shiftKey) {
      ev.preventDefault();
      this.enviar();
    }
  }

  // ---------- apresentacao ----------

  protected iniciais(nome: string): string {
    const partes = nome.replace(/[^\p{L}\p{N} ]/gu, '').trim().split(/\s+/).filter(Boolean);
    if (partes.length === 0) return '?';
    return (partes[0][0] + (partes.length > 1 ? partes[partes.length - 1][0] : '')).toUpperCase();
  }

  /** Contato sem nome vem so com o telefone (digitos): mostra formatado. */
  protected nomeExibido(nome: string): string {
    return /^\d{10,15}$/.test(nome) ? formatarTelefone(nome) : nome;
  }

  /** Hora se for de hoje, senao dia/mes. */
  protected formatoLista(iso: string): string {
    return new Date(iso).toDateString() === new Date().toDateString() ? 'HH:mm' : 'dd/MM';
  }

  protected rotuloSituacao(s: SituacaoConversa): string {
    return s === 'EM_ATENDIMENTO' ? 'Em atendimento' : s === 'FINALIZADA' ? 'Finalizada' : 'Assistente';
  }

  protected classeStatusPedido(p: PedidoConversa): string {
    return p.status === 'RESOLVIDO' ? 'pp-badge--ok' : p.status === 'NOVO' ? 'pp-badge--warn' : '';
  }

  protected rotuloStatusPedido(p: PedidoConversa): string {
    return p.status === 'RESOLVIDO' ? 'Resolvido' : p.status === 'NOVO' ? 'Novo' : 'Em atendimento';
  }

  /** A mensagem nao guarda quem escreveu (so BOT ou ATENDENTE): "Equipe" evita o rotulo mudar quando a conversa termina. */
  protected autor(m: MensagemConversa): string {
    return m.origem === 'BOT' ? 'Assistente' : 'Equipe';
  }

  /** Previa da lista sem os asteriscos do negrito do WhatsApp. */
  protected previa(texto: string | null): string {
    return (texto ?? '').replace(/\*/g, '').replace(/\s+/g, ' ');
  }

  /** *negrito* do WhatsApp sem innerHTML: o texto vem de terceiros e nunca vira HTML. */
  protected trechos(texto: string): Trecho[] {
    const saida: Trecho[] = [];
    const re = /\*([^*\n]+)\*/g;
    let fim = 0;
    for (let m = re.exec(texto); m; m = re.exec(texto)) {
      if (m.index > fim) saida.push({ texto: texto.slice(fim, m.index), negrito: false });
      saida.push({ texto: m[1], negrito: true });
      fim = m.index + m[0].length;
    }
    if (fim < texto.length) saida.push({ texto: texto.slice(fim), negrito: false });
    return saida;
  }

  // ---------- atualizacao ----------

  /** Chamada a cada ciclo: lista, mensagens novas e situacao da conversa aberta. */
  private atualizar(): void {
    this.carregarLista(true);
    const id = this.selecionadaId();
    if (id == null) return;
    this.atualizarMensagens(id);
    this.recarregarDetalhe(id);
  }

  /** `silencioso`: na atualizacao automatica uma falha passageira nao abre aviso por cima do que a pessoa esta fazendo. */
  private carregarLista(silencioso = false): void {
    this.api.conversas(this.filtro(), this.busca()).subscribe({
      next: (l) => this.lista.set(l),
      error: (e) => {
        if (!silencioso) this.erro.set(mensagemDeErro(e));
      },
    });
  }

  private recarregarDetalhe(id: number): void {
    this.api.conversa(id).subscribe({ next: (d) => this.aoMudar(id, () => this.detalhe.set(d)) });
  }

  private atualizarMensagens(id: number): void {
    const ultimo = this.mensagens().at(-1)?.id;
    this.api.mensagensConversa(id, ultimo).subscribe({
      next: (novas) =>
        this.aoMudar(id, () => {
          if (novas.length === 0) return;
          this.acrescentar(novas);
          this.rolarParaFim();
          if (novas.some((m) => m.direcao === 'ENTRADA')) this.marcarLida(id);
        }),
    });
  }

  private marcarLida(id: number): void {
    this.api.marcarConversaLida(id).subscribe({ next: () => this.carregarLista() });
  }

  /** Junta mensagens sem repetir (o envio e a atualizacao automatica podem trazer a mesma). */
  private acrescentar(novas: MensagemConversa[]): void {
    const atuais = this.mensagens();
    const ids = new Set(atuais.map((m) => m.id));
    const extras = novas.filter((m) => !ids.has(m.id));
    if (extras.length) this.mensagens.set([...atuais, ...extras]);
  }

  /** Ignora respostas atrasadas de uma conversa que ja nao esta aberta. */
  private aoMudar(id: number, acao: () => void): void {
    if (this.selecionadaId() === id) acao();
  }

  private rolarParaFim(): void {
    setTimeout(() => {
      const el = this.fio()?.nativeElement;
      if (el) el.scrollTop = el.scrollHeight;
    });
  }
}
