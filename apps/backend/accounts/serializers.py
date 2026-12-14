import re

from django.contrib.auth.password_validation import validate_password
from django.core.exceptions import ValidationError as DjangoValidationError
from rest_framework import serializers

from .mcp import BY_ID
from .models import (
    AuditEvent,
    DevicePairing,
    DeviceToken,
    GlobalSettings,
    McpToken,
    User,
)


class UserSerializer(serializers.ModelSerializer):
    has_avatar = serializers.SerializerMethodField()
    display_name = serializers.SerializerMethodField()

    class Meta:
        model = User
        fields = (
            "id",
            "email",
            "username",
            "first_name",
            "last_name",
            "display_name",
            "has_avatar",
            "avatar_updated_at",
            "status",
            "is_global_admin",
            "totp_enabled",
            "date_joined",
        )
        read_only_fields = fields

    def get_has_avatar(self, obj: User) -> bool:
        return obj.avatar is not None

    def get_display_name(self, obj: User) -> str:
        return obj.get_full_name()


MAX_IDENTIFIER_LENGTH = 254
MAX_PASSWORD_LENGTH = 128


class RegisterSerializer(serializers.Serializer):
    email = serializers.EmailField(max_length=MAX_IDENTIFIER_LENGTH)
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    password_confirm = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )

    def validate_email(self, value: str) -> str:
        # La verifica dei duplicati resta nella view: la risposta deve essere
        # identica a una registrazione riuscita per non rivelare se l'email è
        # già associata a un account (BUG-007).
        return value.strip().lower()

    def validate(self, attrs):
        if attrs["password"] != attrs["password_confirm"]:
            raise serializers.ValidationError(
                {"password_confirm": "Le password non coincidono."}
            )
        try:
            validate_password(attrs["password"])
        except DjangoValidationError as exc:
            raise serializers.ValidationError({"password": list(exc.messages)}) from exc
        return attrs

    def create(self, validated_data) -> User:
        validated_data.pop("password_confirm")
        password = validated_data.pop("password")
        mode = GlobalSettings.load().registration_mode
        status = (
            User.Status.ACTIVE
            if mode == GlobalSettings.RegistrationMode.OPEN
            else User.Status.PENDING
        )
        user = User(email=validated_data["email"], status=status)
        user.set_password(password)
        user.save()
        return user


class LoginSerializer(serializers.Serializer):
    identifier = serializers.CharField(max_length=MAX_IDENTIFIER_LENGTH)
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    device_name = serializers.CharField(
        required=False, allow_blank=True, max_length=100
    )
    platform = serializers.CharField(
        required=False, allow_blank=True, max_length=32, default="android"
    )

    def validate_identifier(self, value: str) -> str:
        identifier = value.strip()
        if not identifier:
            raise serializers.ValidationError(
                "Inserisci l'email o il nome utente."
            )
        return identifier


class SetupSerializer(serializers.Serializer):
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    password_confirm = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )

    def validate(self, attrs):
        if attrs["password"] != attrs["password_confirm"]:
            raise serializers.ValidationError(
                {"password_confirm": "Le password non coincidono."}
            )
        return attrs


class ProfileUpdateSerializer(serializers.Serializer):
    email = serializers.EmailField(
        required=False, allow_blank=True, max_length=MAX_IDENTIFIER_LENGTH
    )
    username = serializers.CharField(
        required=False, allow_blank=True, max_length=150
    )
    first_name = serializers.CharField(
        required=False, allow_blank=True, max_length=80
    )
    last_name = serializers.CharField(
        required=False, allow_blank=True, max_length=80
    )

    def validate_email(self, value: str) -> str:
        email = value.strip().lower()
        if not email:
            return email
        queryset = User.objects.filter(email__iexact=email)
        if self.context["request"].user.pk:
            queryset = queryset.exclude(pk=self.context["request"].user.pk)
        if queryset.exists():
            raise serializers.ValidationError("Esiste già un account con questa email.")
        return email

    def validate_username(self, value: str) -> str:
        username = value.strip()
        if not username:
            return ""
        if len(username) < 3:
            raise serializers.ValidationError(
                "Il nome utente deve avere almeno 3 caratteri."
            )
        if not re.fullmatch(r"[A-Za-z0-9._-]+", username):
            raise serializers.ValidationError(
                "Usa solo lettere, numeri, punto, trattino e underscore."
            )
        if username.lower() == "admin" and not self.context[
            "request"
        ].user.is_global_admin:
            raise serializers.ValidationError("Questo nome utente è riservato.")
        queryset = User.objects.filter(username__iexact=username)
        if self.context["request"].user.pk:
            queryset = queryset.exclude(pk=self.context["request"].user.pk)
        if queryset.exists():
            raise serializers.ValidationError(
                "Esiste già un account con questo nome utente."
            )
        return username


class PasswordChangeSerializer(serializers.Serializer):
    current_password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    new_password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    new_password_confirm = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    revoke_other_devices = serializers.BooleanField(
        required=False, default=False
    )

    def validate_current_password(self, value: str) -> str:
        user = self.context["request"].user
        if not user.check_password(value):
            raise serializers.ValidationError("La password attuale non è corretta.")
        return value

    def validate(self, attrs):
        if attrs["new_password"] != attrs["new_password_confirm"]:
            raise serializers.ValidationError(
                {"new_password_confirm": "Le password non coincidono."}
            )
        try:
            validate_password(
                attrs["new_password"], user=self.context["request"].user
            )
        except DjangoValidationError as exc:
            raise serializers.ValidationError(
                {"new_password": list(exc.messages)}
            ) from exc
        return attrs


class GlobalSettingsSerializer(serializers.ModelSerializer):
    class Meta:
        model = GlobalSettings
        fields = ("registration_mode", "setup_completed")
        read_only_fields = ("setup_completed",)


class DeviceTokenSerializer(serializers.ModelSerializer):
    is_current = serializers.SerializerMethodField()

    class Meta:
        model = DeviceToken
        fields = (
            "id",
            "name",
            "platform",
            "prefix",
            "created_at",
            "last_used_at",
            "revoked_at",
            "is_current",
        )
        read_only_fields = fields

    def get_is_current(self, obj: DeviceToken) -> bool:
        return self.context.get("current_token_id") == obj.pk


class DeviceTokenRenameSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100, allow_blank=True)


class DevicePairingSerializer(serializers.ModelSerializer):
    class Meta:
        model = DevicePairing
        fields = (
            "id",
            "status",
            "created_at",
            "expires_at",
            "new_device_name",
            "new_device_platform",
            "claimed_at",
            "approved_at",
            "consumed_at",
        )
        read_only_fields = fields


class PairingClaimSerializer(serializers.Serializer):
    code = serializers.CharField(max_length=128)
    device_name = serializers.CharField(
        required=False, allow_blank=True, max_length=100
    )
    platform = serializers.CharField(
        required=False, allow_blank=True, max_length=32, default="android"
    )


class PairingClaimTokenSerializer(serializers.Serializer):
    claim_token = serializers.CharField(max_length=128)


class TwoFactorVerifySerializer(serializers.Serializer):
    challenge = serializers.CharField(max_length=2048)
    code = serializers.CharField(max_length=64)


class TwoFactorConfirmSerializer(serializers.Serializer):
    code = serializers.CharField(max_length=64)


class TwoFactorDisableSerializer(serializers.Serializer):
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    code = serializers.CharField(max_length=64)


class TwoFactorRecoveryCodesSerializer(serializers.Serializer):
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    code = serializers.CharField(max_length=64)


class AuditEventSerializer(serializers.ModelSerializer):
    actor_label = serializers.SerializerMethodField()

    class Meta:
        model = AuditEvent
        fields = (
            "id",
            "action",
            "actor",
            "actor_label",
            "target",
            "ip",
            "user_agent",
            "metadata",
            "created_at",
        )
        read_only_fields = fields

    def get_actor_label(self, obj: AuditEvent) -> str:
        return obj.actor.get_full_name() if obj.actor else ""


class McpTokenSerializer(serializers.ModelSerializer):
    class Meta:
        model = McpToken
        fields = (
            "id",
            "name",
            "prefix",
            "permissions",
            "created_at",
            "last_used_at",
            "revoked_at",
        )
        read_only_fields = fields


class McpTokenCreateSerializer(serializers.Serializer):
    name = serializers.CharField(max_length=100)
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )


class McpPermissionsSerializer(serializers.Serializer):
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )
    permissions = serializers.DictField(
        child=serializers.CharField(max_length=8)
    )

    def validate_permissions(self, value):
        cleaned: dict[str, str] = {}
        for operation_id, level in value.items():
            operation = BY_ID.get(operation_id)
            if operation is None:
                raise serializers.ValidationError(
                    f"Operazione MCP sconosciuta: {operation_id}"
                )
            expected = "read" if operation.kind == "read" else "write"
            if level not in {"off", expected}:
                raise serializers.ValidationError(
                    f"Livello non valido per {operation_id}: {level}"
                )
            if level != "off":
                cleaned[operation_id] = level
        return cleaned


class McpTokenRevokeSerializer(serializers.Serializer):
    password = serializers.CharField(
        write_only=True, trim_whitespace=False, max_length=MAX_PASSWORD_LENGTH
    )


class McpServiceToggleSerializer(serializers.Serializer):
    enabled = serializers.BooleanField()
