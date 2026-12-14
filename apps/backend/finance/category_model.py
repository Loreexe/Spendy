"""Suggerimento categoria con una rete neurale leggera, per profilo (IDEA-018).

Il modello è volutamente piccolo e senza dipendenze: una rete a uno strato
nascosto addestrata con discesa del gradiente sulle descrizioni dei movimenti
del singolo profilo. Non esce dal processo Django, non usa servizi esterni e
non condivide dati tra profili. Se non ci sono abbastanza esempi, o il modello
non è sicuro, il chiamante ricade sulla regola storica e poi su "Altro".
"""

from __future__ import annotations

import hashlib
import math
import random
import threading
import unicodedata
from dataclasses import dataclass
from decimal import Decimal

from django.db.models import Count, Max

from .models import DEFAULT_CATEGORY_NAME, Category, Profile, Transaction

FEATURE_DIM = 192
HIDDEN_DIM = 10
MIN_EXAMPLES = 30
MAX_EXAMPLES = 250
MIN_CLASSES = 2
MIN_CLASS_EXAMPLES = 2
CONFIDENCE_THRESHOLD = 0.45
EPOCHS = 45
LEARNING_RATE = 0.18
L2 = 0.0005
CACHE_LIMIT = 64


@dataclass(frozen=True)
class Prediction:
    category: Category
    confidence: float


@dataclass(frozen=True)
class _Model:
    classes: tuple[Category, ...]
    w1: tuple[tuple[float, ...], ...]
    b1: tuple[float, ...]
    w2: tuple[tuple[float, ...], ...]
    b2: tuple[float, ...]

    def probabilities(self, features: list[int]) -> list[float]:
        hidden = list(self.b1)
        for feature in features:
            row = self.w1[feature]
            for index in range(HIDDEN_DIM):
                hidden[index] += row[index]
        hidden = [math.tanh(value) for value in hidden]
        logits = list(self.b2)
        for index in range(HIDDEN_DIM):
            value = hidden[index]
            row = self.w2[index]
            for class_index in range(len(self.classes)):
                logits[class_index] += value * row[class_index]
        return _softmax(logits)


_CACHE: dict[int, tuple[tuple, _Model | None]] = {}
_CACHE_LOCK = threading.Lock()
# Un lock per profilo: profili diversi possono addestrare in parallelo senza
# serializzarsi sul lock globale della cache (BE-CAT-01).
_PROFILE_LOCKS: dict[int, threading.Lock] = {}


def _normalize(text: str) -> str:
    decomposed = unicodedata.normalize("NFKD", text or "")
    plain = "".join(char for char in decomposed if not unicodedata.combining(char))
    return " ".join(plain.lower().split())


def _hash(feature: str) -> int:
    digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
    return int.from_bytes(digest, "big") % FEATURE_DIM


def _features(
    description: str,
    account_id: int | None,
    amount: Decimal | None,
    kind: str,
) -> list[int]:
    text = _normalize(description)
    features: set[str] = {f"k:{kind or 'expense'}"}
    if account_id:
        features.add(f"a:{account_id}")
    if amount is not None:
        cents = max(0, int(amount * 100))
        bucket = 0
        while cents > 1:
            cents //= 2
            bucket += 1
        features.add(f"m:{bucket}")
    for token in text.split():
        features.add(f"w:{token}")
        padded = f"^{token}$"
        for size in (3, 4, 5):
            for start in range(max(0, len(padded) - size + 1)):
                features.add(f"c:{padded[start:start + size]}")
    return sorted({_hash(feature) for feature in features})


def _softmax(values: list[float]) -> list[float]:
    maximum = max(values)
    exponentials = [math.exp(value - maximum) for value in values]
    total = sum(exponentials) or 1.0
    return [value / total for value in exponentials]


def _fingerprint(profile: Profile) -> tuple:
    stats = Transaction.objects.filter(profile=profile).aggregate(
        count=Count("id"),
        last=Max("updated_at"),
        deleted=Max("deleted_at"),
    )
    categories = tuple(
        Category.objects.filter(profile=profile)
        .order_by("id")
        .values_list("id", "name")
    )
    return (stats["count"], stats["last"], stats["deleted"], categories)


def _training_data(profile: Profile) -> tuple[list[Category], list[tuple[list[int], int]]] | None:
    categories = [
        category
        for category in Category.objects.filter(profile=profile)
        .exclude(name=DEFAULT_CATEGORY_NAME)
        .order_by("id")
    ]
    transactions = list(
        Transaction.objects.filter(
            profile=profile,
            is_deleted=False,
            category__isnull=False,
        )
        .exclude(
            kind__in=[
                Transaction.Kind.OPENING,
                Transaction.Kind.TRANSFER,
                Transaction.Kind.INVESTMENT_BUY,
                Transaction.Kind.INVESTMENT_SELL,
                Transaction.Kind.INVESTMENT_DIVIDEND,
            ]
        )
        .prefetch_related("lines")
        .order_by("-date", "-time", "-id")[:MAX_EXAMPLES]
    )
    labelled: list[tuple[Category, Transaction, int | None]] = []
    for transaction in transactions:
        category = next(
            (item for item in categories if item.pk == transaction.category_id),
            None,
        )
        if category is None or len(transaction.description.strip()) < 3:
            continue
        account_id = next(
            (line.account_id for line in transaction.lines.all() if line.account_id),
            None,
        )
        labelled.append((category, transaction, account_id))

    counts: dict[int, int] = {}
    for category, _, _ in labelled:
        counts[category.pk] = counts.get(category.pk, 0) + 1
    usable = [
        category
        for category in categories
        if counts.get(category.pk, 0) >= MIN_CLASS_EXAMPLES
    ]
    if len(usable) < MIN_CLASSES:
        return None
    class_index = {category.pk: index for index, category in enumerate(usable)}
    samples = [
        (
            _features(
                transaction.description,
                account_id,
                transaction.amount,
                transaction.kind,
            ),
            class_index[category.pk],
        )
        for category, transaction, account_id in labelled
        if category.pk in class_index
    ]
    if len(samples) < MIN_EXAMPLES:
        return None
    return usable, samples


def _train(profile: Profile) -> _Model | None:
    prepared = _training_data(profile)
    if prepared is None:
        return None
    classes, samples = prepared
    rng = random.Random(42)
    w1 = [
        [rng.uniform(-0.08, 0.08) for _ in range(HIDDEN_DIM)]
        for _ in range(FEATURE_DIM)
    ]
    b1 = [0.0 for _ in range(HIDDEN_DIM)]
    w2 = [
        [rng.uniform(-0.08, 0.08) for _ in range(len(classes))]
        for _ in range(HIDDEN_DIM)
    ]
    b2 = [0.0 for _ in range(len(classes))]

    learning_rate = LEARNING_RATE
    for _ in range(EPOCHS):
        rng.shuffle(samples)
        for features, target in samples:
            # Forward: solo le feature attive contribuiscono allo strato nascosto.
            hidden = list(b1)
            for feature in features:
                row = w1[feature]
                for index in range(HIDDEN_DIM):
                    hidden[index] += row[index]
            hidden = [math.tanh(value) for value in hidden]
            logits = list(b2)
            for index in range(HIDDEN_DIM):
                value = hidden[index]
                row = w2[index]
                for class_index in range(len(classes)):
                    logits[class_index] += value * row[class_index]
            probabilities = _softmax(logits)
            output_gradient = probabilities[:]
            output_gradient[target] -= 1.0

            hidden_gradient = [0.0 for _ in range(HIDDEN_DIM)]
            for index in range(HIDDEN_DIM):
                value = hidden[index]
                row = w2[index]
                for class_index in range(len(classes)):
                    gradient = output_gradient[class_index]
                    hidden_gradient[index] += row[class_index] * gradient
                    row[class_index] -= learning_rate * (
                        value * gradient + L2 * row[class_index]
                    )
                hidden_gradient[index] *= 1.0 - value * value
                b1[index] -= learning_rate * hidden_gradient[index]
                for feature in features:
                    w1[feature][index] -= learning_rate * (
                        hidden_gradient[index] + L2 * w1[feature][index]
                    )
            for class_index in range(len(classes)):
                b2[class_index] -= learning_rate * output_gradient[class_index]
        learning_rate *= 0.97

    return _Model(
        classes=tuple(classes),
        w1=tuple(tuple(row) for row in w1),
        b1=tuple(b1),
        w2=tuple(tuple(row) for row in w2),
        b2=tuple(b2),
    )


def _model_for(profile: Profile) -> _Model | None:
    profile_id = profile.pk
    with _CACHE_LOCK:
        lock = _PROFILE_LOCKS.get(profile_id)
        if lock is None:
            lock = threading.Lock()
            _PROFILE_LOCKS[profile_id] = lock
    with lock:
        fingerprint = _fingerprint(profile)
        with _CACHE_LOCK:
            cached = _CACHE.get(profile_id)
            if cached is not None and cached[0] == fingerprint:
                return cached[1]
        # Addestramento fuori dal lock globale: gli altri profili non
        # aspettano e il doppio controllo sotto lock evita cache stantie.
        model = _train(profile)
        with _CACHE_LOCK:
            _CACHE[profile_id] = (fingerprint, model)
            if len(_CACHE) > CACHE_LIMIT:
                _CACHE.pop(next(iter(_CACHE)))
        return model


def predict_category(
    profile: Profile,
    description: str,
    *,
    account_id: int | None = None,
    amount: Decimal | None = None,
    kind: str = Transaction.Kind.EXPENSE,
) -> Prediction | None:
    """Predizione per il profilo, oppure ``None`` se il modello non è pronto."""
    if len(description.strip()) < 3:
        return None
    try:
        model = _model_for(profile)
    except Exception:
        # Un errore nel modello non deve mai bloccare il suggerimento storico.
        return None
    if model is None:
        return None
    probabilities = model.probabilities(
        _features(description, account_id, amount, kind)
    )
    if not probabilities:
        return None
    best_index = max(range(len(probabilities)), key=probabilities.__getitem__)
    return Prediction(
        category=model.classes[best_index],
        confidence=probabilities[best_index],
    )


def clear_cache(profile: Profile | None = None) -> None:
    """Svuota la cache (test, import o modifiche massive)."""
    with _CACHE_LOCK:
        if profile is None:
            _CACHE.clear()
        else:
            _CACHE.pop(profile.pk, None)
