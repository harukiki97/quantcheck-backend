#!/usr/bin/env bash
set -euo pipefail

PROJECT_ID="${PROJECT_ID:?Set PROJECT_ID}"
REGION="${REGION:-asia-northeast3}"
SERVICE_NAME="${SERVICE_NAME:-quantcheck-api}"
INSTANCE_NAME="${INSTANCE_NAME:-quantcheck-postgres}"
DB_NAME="${DB_NAME:-quantcheck}"
DB_USER="${DB_USER:-quantcheck}"
DB_PASSWORD="${DB_PASSWORD:?Set DB_PASSWORD}"
JWT_SECRET="${JWT_SECRET:?Set JWT_SECRET}"
GOOGLE_WEB_CLIENT_ID="${GOOGLE_WEB_CLIENT_ID:-1043079409114-gpmn3hmpik462ommf2h4lgbhae52f84c.apps.googleusercontent.com}"
KAKAO_APP_ID="${KAKAO_APP_ID:-1454440}"
MAIL_FROM="${MAIL_FROM:-onboarding@resend.dev}"
ARTIFACT_REPO="${ARTIFACT_REPO:-quantcheck}"
DB_PASSWORD_SECRET="${DB_PASSWORD_SECRET:-quantcheck-db-password}"
JWT_SECRET_NAME="${JWT_SECRET_NAME:-quantcheck-jwt-secret}"
RESEND_API_KEY_SECRET="${RESEND_API_KEY_SECRET:-quantcheck-resend-api-key}"
IMAGE="${REGION}-docker.pkg.dev/${PROJECT_ID}/${ARTIFACT_REPO}/${SERVICE_NAME}:$(date +%Y%m%d%H%M%S)"
INSTANCE_CONNECTION_NAME="${PROJECT_ID}:${REGION}:${INSTANCE_NAME}"
PROJECT_NUMBER="$(gcloud projects describe "${PROJECT_ID}" --format='value(projectNumber)')"
CLOUD_RUN_SA="${PROJECT_NUMBER}-compute@developer.gserviceaccount.com"
CLOUD_BUILD_SA="${PROJECT_NUMBER}@cloudbuild.gserviceaccount.com"

gcloud config set project "${PROJECT_ID}"
gcloud services enable run.googleapis.com cloudbuild.googleapis.com sqladmin.googleapis.com secretmanager.googleapis.com artifactregistry.googleapis.com

if ! gcloud artifacts repositories describe "${ARTIFACT_REPO}" --location="${REGION}" >/dev/null 2>&1; then
  gcloud artifacts repositories create "${ARTIFACT_REPO}" \
    --repository-format=docker \
    --location="${REGION}" \
    --description="QuantCheck container images"
fi

gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${CLOUD_RUN_SA}" \
  --role="roles/cloudsql.client" \
  --quiet >/dev/null

gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${CLOUD_BUILD_SA}" \
  --role="roles/artifactregistry.writer" \
  --quiet >/dev/null || true

gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${CLOUD_RUN_SA}" \
  --role="roles/secretmanager.secretAccessor" \
  --quiet >/dev/null || true

for ROLE in roles/storage.objectViewer roles/storage.objectCreator roles/artifactregistry.writer roles/logging.logWriter; do
  gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
    --member="serviceAccount:${CLOUD_RUN_SA}" \
    --role="${ROLE}" \
    --quiet >/dev/null || true
done

if ! gcloud sql instances describe "${INSTANCE_NAME}" >/dev/null 2>&1; then
  gcloud sql instances create "${INSTANCE_NAME}" \
    --database-version=POSTGRES_15 \
    --tier=db-f1-micro \
    --region="${REGION}" \
    --storage-type=SSD \
    --storage-size=10GB \
    --availability-type=zonal
fi

if ! gcloud sql databases describe "${DB_NAME}" --instance="${INSTANCE_NAME}" >/dev/null 2>&1; then
  gcloud sql databases create "${DB_NAME}" --instance="${INSTANCE_NAME}"
fi

gcloud sql users create "${DB_USER}" --instance="${INSTANCE_NAME}" --password="${DB_PASSWORD}" >/dev/null 2>&1 || \
gcloud sql users set-password "${DB_USER}" --instance="${INSTANCE_NAME}" --password="${DB_PASSWORD}"

if ! gcloud secrets describe "${DB_PASSWORD_SECRET}" >/dev/null 2>&1; then
  gcloud secrets create "${DB_PASSWORD_SECRET}" --replication-policy=automatic >/dev/null
fi
printf "%s" "${DB_PASSWORD}" | gcloud secrets versions add "${DB_PASSWORD_SECRET}" --data-file=- >/dev/null

if ! gcloud secrets describe "${JWT_SECRET_NAME}" >/dev/null 2>&1; then
  gcloud secrets create "${JWT_SECRET_NAME}" --replication-policy=automatic >/dev/null
fi
printf "%s" "${JWT_SECRET}" | gcloud secrets versions add "${JWT_SECRET_NAME}" --data-file=- >/dev/null

gcloud builds submit . \
  --config=infra/gcp/cloudbuild.yaml \
  --substitutions="_IMAGE=${IMAGE}"

DATABASE_URL="jdbc:postgresql:///${DB_NAME}?cloudSqlInstance=${INSTANCE_CONNECTION_NAME}&socketFactory=com.google.cloud.sql.postgres.SocketFactory"

gcloud run deploy "${SERVICE_NAME}" \
  --image="${IMAGE}" \
  --region="${REGION}" \
  --platform=managed \
  --allow-unauthenticated \
  --add-cloudsql-instances="${INSTANCE_CONNECTION_NAME}" \
  --cpu=1 \
  --memory=1Gi \
  --min-instances=0 \
  --max-instances=3 \
  --no-cpu-throttling \
  --set-env-vars="DATABASE_URL=${DATABASE_URL},DATABASE_USER=${DB_USER},GOOGLE_WEB_CLIENT_ID=${GOOGLE_WEB_CLIENT_ID},KAKAO_APP_ID=${KAKAO_APP_ID},MAIL_FROM=${MAIL_FROM}" \
  --set-secrets="DATABASE_PASSWORD=${DB_PASSWORD_SECRET}:latest,JWT_SECRET=${JWT_SECRET_NAME}:latest,RESEND_API_KEY=${RESEND_API_KEY_SECRET}:latest"

SERVICE_URL="$(gcloud run services describe "${SERVICE_NAME}" --region="${REGION}" --format='value(status.url)')"
echo "Backend deployed: ${SERVICE_URL}"
echo "Android BASE_URL: ${SERVICE_URL}/api/v1/"
echo "Privacy Policy URL: ${SERVICE_URL}/legal/privacy"
echo "Terms URL: ${SERVICE_URL}/legal/terms"
