/**
 * Reusable modal, confirmation dialog, and toast helpers for StokOpname Web Admin.
 * Extracted from app.js to keep the main controller modular and maintainable.
 */
import { esc } from "./utils.js?v=2.2.8";

const modalRoot = document.getElementById("modal-root");
const toastRoot = document.getElementById("toast-root");

let onCloseHook = null;

export function setModalCloseHook(fn) {
  onCloseHook = typeof fn === "function" ? fn : null;
}

export function getModalRoot() {
  return modalRoot;
}

export function toast(message, type = "info") {
  if (!toastRoot) return;
  const el = document.createElement("div");
  el.className = `toast ${type}`;
  el.textContent = message;
  toastRoot.appendChild(el);
  setTimeout(() => {
    el.remove();
  }, 4000);
}

export function closeModal() {
  if (onCloseHook) onCloseHook();
  if (modalRoot) modalRoot.innerHTML = "";
}

export function openModal({ title, bodyHtml, footerHtml, large = false }) {
  if (!modalRoot) return;
  modalRoot.innerHTML = `
    <div class="modal-backdrop" data-modal-backdrop>
      <div class="modal ${large ? "modal-lg" : ""}" role="dialog" aria-modal="true">
        <div class="modal-header">
          <h3>${esc(title)}</h3>
          <button class="btn btn-sm" data-modal-close>Tutup</button>
        </div>
        <div class="modal-body">${bodyHtml}</div>
        ${footerHtml ? `<div class="modal-footer">${footerHtml}</div>` : ""}
      </div>
    </div>
  `;
}

export function openConfirmModal({ title, message, confirmLabel = "Lanjutkan", danger = false, onConfirm }) {
  openModal({
    title,
    bodyHtml: `<p style="margin:0;color:var(--text-muted);">${esc(message)}</p>`,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn ${danger ? "btn-danger" : "btn-primary"}" id="modal-confirm-btn">${esc(confirmLabel)}</button>
    `
  });
  document.getElementById("modal-confirm-btn")?.addEventListener("click", async () => {
    const btn = document.getElementById("modal-confirm-btn");
    if (btn) btn.disabled = true;
    try {
      await onConfirm();
      closeModal();
    } catch (err) {
      toast(err.message || "Gagal memproses tindakan.", "error");
      if (btn) btn.disabled = false;
    }
  });
}

export function openTypedConfirmModal({ title, message, phrase = "HAPUS", confirmLabel = "Konfirmasi Hapus", onConfirm }) {
  openModal({
    title,
    bodyHtml: `
      <div class="error-box" style="margin-bottom:4px;">${esc(message)}</div>
      <div class="field">
        <label>Ketik <strong class="mono">${esc(phrase)}</strong> untuk mengonfirmasi tindakan permanen ini:</label>
        <input class="input mono confirm-phrase-input" id="typed-confirm-input" autocomplete="off" placeholder="${esc(phrase)}" />
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-danger" id="typed-confirm-btn" disabled>${esc(confirmLabel)}</button>
    `
  });
  const input = document.getElementById("typed-confirm-input");
  const btn = document.getElementById("typed-confirm-btn");
  input?.focus();
  input?.addEventListener("input", () => {
    if (btn) btn.disabled = input.value.trim().toUpperCase() !== phrase.toUpperCase();
  });
  btn?.addEventListener("click", async () => {
    if (!input || input.value.trim().toUpperCase() !== phrase.toUpperCase()) return;
    btn.disabled = true;
    try {
      await onConfirm();
      closeModal();
    } catch (err) {
      toast(err.message || "Gagal memproses tindakan.", "error");
      btn.disabled = false;
    }
  });
}
