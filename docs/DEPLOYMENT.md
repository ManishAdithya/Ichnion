# Deploying to AWS

This is the full design: ECS Fargate, RDS and a load balancer. For one small EC2 machine that fits sign-up credits, see
[FREE_HOSTING.md](FREE_HOSTING.md).

> **Not verified.** The Terraform passes `fmt`, `validate` and `terraform test`, which runs it
> against a simulated AWS, and the workflows pass `actionlint`. Nothing has been applied to an
> AWS account, so expect to fix small things on the first run. Applying it costs money: see [COSTS.md](COSTS.md).

You need an AWS account, a domain, Terraform 1.11 or later, and the repository on GitHub.

## Interface only, on Vercel

`frontend/vercel.json` hosts the interface without a backend: `cd frontend && vercel --prod`. The build sets `VITE_PREVIEW_ONLY`, which
shows a notice and stops every request in the browser, so nobody's password is sent anywhere. The API, worker, database and queues
cannot run on Vercel. Once they are hosted, remove that variable and add a rewrite from `/api/` to the API.

## Once per account

1. Create a private S3 bucket with versioning for Terraform state.
2. Request an ACM certificate for your address in the region you will use.
3. Create the image repositories and the roles for GitHub:

   ```sh
   cd infrastructure/terraform/environments/shared
   cp backend.hcl.example backend.hcl                  # edit both
   cp terraform.tfvars.example terraform.tfvars
   terraform init -backend-config=backend.hcl
   terraform apply
   ```

   If the account already has a GitHub OIDC provider, import it first:
   `terraform import aws_iam_openid_connect_provider.github arn:aws:iam::ACCOUNT:oidc-provider/token.actions.githubusercontent.com`

4. In GitHub, create the environments `dev` and `prod`. **Add required reviewers to `prod`**, and limit both to the `main`
   branch. The approval step does not exist until you do this.
5. Set the variables. None is secret.

   | Scope | Variable | Value |
   |---|---|---|
   | Repository | `AWS_REGION`, `TF_STATE_BUCKET` | yours |
   | Repository | `IMAGE_REGISTRY` | output `image_registry` |
   | Repository | `AWS_BUILD_ROLE_ARN` | output `role_arns.build` |
   | Environment | `AWS_DEPLOY_ROLE_ARN` | output `role_arns.dev` or `.prod` |
   | Environment | `BASE_URL`, `CERTIFICATE_ARN`, `EMAIL_DOMAIN`, `ALERT_EMAIL` | yours |
   | Environment | `ADMIN_EMAILS` | a JSON list: `["you@example.com"]` |

## Deploy

Run the **Deploy** workflow from `main` and choose an environment. It checks that CI passed for the commit, builds ARM images
tagged with the commit, waits for approval, applies Terraform and checks that the site answers.

After the first deployment:

1. Point your domain at the `load_balancer_dns` output.
2. Add the `email_dkim_records` output to your DNS.
3. New SES accounts can only write to verified addresses. Request production access in the SES console, or nobody will receive
   their confirmation email.
4. Confirm the SNS subscription that arrives at `ALERT_EMAIL`.

To deploy from your own machine, use `environments/dev` with its example files and the same `init`, `plan` and `apply`.

## Roll back

Run the workflow again from an earlier commit, or apply with an earlier `image_tag`. ECS also returns to the previous version by
itself when new tasks fail their health checks. Database migrations only go forward, so write them to work with the previous
version too.

## When an alarm fires

| Alarm | Look at |
|---|---|
| `dead-letters-*` | Worker logs for the correlation id in the message. Fix the cause, then use **Start DLQ redrive** in the SQS console. Replaying is safe. |
| `stale-jobs` | Is the worker service running? Raise `worker_max_count` if it is busy rather than broken. |
| `scheduler-errors` | Logs of the scheduler function. Missed ticks need no repair: due monitors are picked up by the next one. |
| `server-errors`, `unhealthy-web` | API logs in `/ecs/<name>/web`. |
| `database-cpu`, `database-storage` | RDS metrics. Storage grows by itself up to 100 GB. |

## Changing the database password

Raise `password_version` in `modules/ichnion/data.tf`, apply, then force a new deployment of both services. Expect errors for
the minute or two until the new tasks run.

## Removing everything

`dev`: `terraform destroy` in `environments/dev`. It deletes the database and all snapshots without keeping a copy.

`prod` is protected. Set `protect_data = false`, apply, then destroy. To keep a final database snapshot, leave `protect_data` on
and turn off deletion protection by hand instead; the bucket must then be emptied by hand too.

Finally destroy `environments/shared` after emptying the ECR repositories, and delete the state bucket.

## Local and AWS differences

| | Local | AWS |
|---|---|---|
| S3, SQS, SES | LocalStack 4.14. **Data is lost when its container restarts**; affected monitors start a new baseline and old versions show "no longer available". | The real services |
| Email | Accepted by LocalStack, moved to Mailpit by a small script | SES, with a sandbox until you leave it |
| Schedule | The worker sends itself a tick (`ICHNION_LOCAL_TICK`) | EventBridge and the scheduler Lambda |
| Credentials | The fixed value `test` | A role per task |
| Permissions | LocalStack does not enforce IAM | Enforced. A missing permission shows up only here. |
| Network | No ACLs or security groups. Application checks still apply. | All layers |
| HTTPS | None, so cookies are not `Secure` | Ends at the load balancer |
