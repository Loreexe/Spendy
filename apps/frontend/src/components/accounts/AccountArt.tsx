import { memo } from "react";
import { Wifi } from "lucide-react";
import type { Account } from "../../api";
import { money } from "../../format";
import { accountTypeLabel, type AccountMaterial } from "./materials";

/**
 * Oggetto del conto: portafoglio per il contante, carta per gli altri tipi.
 * La resa è puramente decorativa; il chiamante fornisce l'etichetta accessibile.
 */
export const AccountArt = memo(function AccountArt({
  account,
  material,
  bare = false,
}: {
  account: Account;
  material: AccountMaterial;
  /** Nasconde nome/importo stampati sull'oggetto (mazzo, ventaglio). */
  bare?: boolean;
}) {
  const type = accountTypeLabel(account);
  const amount = money(account.balance);

  if (account.type === "cash") {
    return (
      <div
        className={`accounts-art accounts-art--wallet acc-mat-${material}`}
        aria-hidden="true"
      >
        <div className="accounts-wallet">
          <div className="accounts-wallet-notes">
            <i />
            <i />
            <i />
          </div>
          <div
            className={`accounts-wallet-body ${
              bare ? "accounts-wallet-body--bare" : ""
            }`}
          >
            <div className="accounts-wallet-pocket">
              <span className="accounts-obj-type">{type}</span>
              <strong className="accounts-obj-name">{account.name}</strong>
              {!bare && <span className="accounts-obj-amount">{amount}</span>}
            </div>
            <span className="accounts-wallet-seam" />
            <span className="accounts-wallet-strap" />
            <span className="accounts-wallet-snap" />
            <img
              className="accounts-wallet-mark"
              src="/logo/spendy-symbol-mono-white.svg"
              alt=""
            />
          </div>
        </div>
      </div>
    );
  }

  return (
    <div
      className={`accounts-art accounts-art--card acc-mat-${material}`}
      aria-hidden="true"
    >
      <div className="accounts-bankcard">
        {account.type === "checking" && <span className="accounts-bankcard-stripe" />}
        <div className="accounts-bankcard-top">
          <span className="accounts-obj-type">{type}</span>
          <span className="accounts-bankcard-brand">Spendy</span>
        </div>
        <div className="accounts-bankcard-id">
          <strong className="accounts-obj-name">{account.name}</strong>
          {!bare && <span className="accounts-obj-amount">{amount}</span>}
        </div>
        <div className="accounts-bankcard-art">
          <span className="accounts-chip" />
          <Wifi
            className="accounts-contactless"
            size={17}
            strokeWidth={1.8}
            aria-hidden="true"
          />
          <img
            className="accounts-bankcard-mark"
            src="/logo/spendy-symbol-mono-white.svg"
            alt=""
          />
        </div>
        <img
          className="accounts-bankcard-watermark"
          src="/logo/spendy-symbol-mono-white.svg"
          alt=""
        />
      </div>
    </div>
  );
});
