/**
 * Copia negli appunti con fallback `execCommand` per l'accesso LAN in HTTP,
 * dove `navigator.clipboard` non è disponibile. Restituisce `true` se la copia
 * è riuscita.
 */
export async function writeClipboard(value: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(value);
    return true;
  } catch {
    // Clipboard API richiede HTTPS/localhost: fallback per l'accesso LAN in HTTP.
    try {
      const area = document.createElement("textarea");
      area.value = value;
      area.setAttribute("readonly", "");
      area.style.position = "fixed";
      area.style.opacity = "0";
      document.body.appendChild(area);
      area.select();
      const copied = document.execCommand("copy");
      area.remove();
      return copied;
    } catch {
      return false;
    }
  }
}
