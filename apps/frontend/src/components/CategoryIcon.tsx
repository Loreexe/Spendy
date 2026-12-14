import {
  BookOpen,
  Briefcase,
  Car,
  Coffee,
  CreditCard,
  Dumbbell,
  Film,
  Fuel,
  Gamepad2,
  Gift,
  GraduationCap,
  HeartPulse,
  House,
  Leaf,
  Music,
  PawPrint,
  PiggyBank,
  Plane,
  Receipt,
  Shirt,
  ShoppingBag,
  ShoppingCart,
  Smartphone,
  Sparkles,
  Stethoscope,
  Tag,
  TrainFront,
  Utensils,
  Wrench,
  type LucideIcon,
} from "lucide-react";

export interface CategoryIconOption {
  /** Nome canonico Lucide usato dal backend (`Category.icon`). */
  name: string;
  /** Etichetta italiana mostrata nella griglia del selettore. */
  label: string;
}

interface CategoryIconEntry extends CategoryIconOption {
  Icon: LucideIcon;
}

/**
 * Catalogo delle icone delle categorie (DC-117). I nomi coincidono con la
 * whitelist del backend; l'ordine parte dalle predefinite e prosegue con il
 * catalogo extra, come nel brief 0.8.4. Unica tabella di etichette e
 * componenti: il lookup a runtime usa una Map per nome.
 */
const CATEGORY_ICON_ENTRIES: CategoryIconEntry[] = [
  { name: "tag", label: "Etichetta", Icon: Tag },
  { name: "shopping-cart", label: "Carrello", Icon: ShoppingCart },
  { name: "house", label: "Casa", Icon: House },
  { name: "car", label: "Auto", Icon: Car },
  { name: "heart-pulse", label: "Salute", Icon: HeartPulse },
  { name: "gamepad-2", label: "Gioco", Icon: Gamepad2 },
  { name: "shopping-bag", label: "Borsa", Icon: ShoppingBag },
  { name: "briefcase", label: "Lavoro", Icon: Briefcase },
  { name: "piggy-bank", label: "Risparmio", Icon: PiggyBank },
  { name: "utensils", label: "Posate", Icon: Utensils },
  { name: "coffee", label: "Caffè", Icon: Coffee },
  { name: "plane", label: "Aereo", Icon: Plane },
  { name: "train-front", label: "Treno", Icon: TrainFront },
  { name: "fuel", label: "Carburante", Icon: Fuel },
  { name: "gift", label: "Regalo", Icon: Gift },
  { name: "music", label: "Musica", Icon: Music },
  { name: "film", label: "Cinema", Icon: Film },
  { name: "dumbbell", label: "Palestra", Icon: Dumbbell },
  { name: "paw-print", label: "Animali", Icon: PawPrint },
  { name: "graduation-cap", label: "Studio", Icon: GraduationCap },
  { name: "stethoscope", label: "Medicina", Icon: Stethoscope },
  { name: "wrench", label: "Riparazioni", Icon: Wrench },
  { name: "smartphone", label: "Telefono", Icon: Smartphone },
  { name: "shirt", label: "Abbigliamento", Icon: Shirt },
  { name: "sparkles", label: "Extra", Icon: Sparkles },
  { name: "receipt", label: "Scontrino", Icon: Receipt },
  { name: "credit-card", label: "Carta", Icon: CreditCard },
  { name: "book-open", label: "Libri", Icon: BookOpen },
  { name: "leaf", label: "Natura", Icon: Leaf },
];

const CATEGORY_ICON_LOOKUP = new Map(
  CATEGORY_ICON_ENTRIES.map((entry) => [entry.name, entry]),
);

const FALLBACK_CATEGORY_ICON = CATEGORY_ICON_LOOKUP.get("tag")!;

export const CATEGORY_ICONS: CategoryIconOption[] = CATEGORY_ICON_ENTRIES.map(
  ({ name, label }) => ({ name, label }),
);

/** Nome dell'icona anche per valori sconosciuti: il fallback è sempre `tag`. */
export function categoryIconName(value?: string | null): string {
  if (value && CATEGORY_ICON_LOOKUP.has(value)) return value;
  return "tag";
}

/** Etichetta italiana di un nome icona (per testi e tooltip). */
export function categoryIconLabel(value?: string | null): string {
  return (
    CATEGORY_ICON_LOOKUP.get(categoryIconName(value)) ?? FALLBACK_CATEGORY_ICON
  ).label;
}

export function categoryIconComponent(value?: string | null): LucideIcon {
  return (
    CATEGORY_ICON_LOOKUP.get(categoryIconName(value)) ?? FALLBACK_CATEGORY_ICON
  ).Icon;
}

/** Icona Lucide di una categoria; decorativa salvo `title` esplicito. */
export function CategoryIcon({
  name,
  size = 18,
  className,
  title,
}: {
  name?: string | null;
  size?: number;
  className?: string;
  title?: string;
}) {
  const Icon = categoryIconComponent(name);
  return (
    <Icon
      size={size}
      strokeWidth={2}
      className={className ?? "category-icon"}
      aria-hidden={title ? undefined : true}
      role={title ? "img" : undefined}
      aria-label={title}
      focusable="false"
    />
  );
}
