# Putting Ichnion online without paying

Two ways to run everything on one small machine. Both use the same files, so you can start with one and move later.

| | AWS with sign-up credits | Any other Linux machine |
|---|---|---|
| Uses | EC2, S3, SQS, Lambda, EventBridge, IAM, CloudWatch, Systems Manager | Only the machine |
| Set up by | Terraform | One script |
| Costs | About $19 a month, taken from credits | Whatever the machine costs, which can be nothing |
| Lasts | Until the credits or six months run out | As long as the machine does |

Needs 2 GB of memory. Idle use was 800 MB when measured. JavaScript rendering is off; it needs about 2 GB more.

## First: an email sender

Ichnion must send confirmation emails. A Gmail account works: turn on two-step verification, then create an
[app password](https://myaccount.google.com/apppasswords). Use that password below, never your real one.

## Option A: AWS

**Check the offer before you start.** On 20 December 2026 [AWS said](https://aws.amazon.com/blogs/aws/aws-free-tier-update-new-customers-can-get-started-and-explore-aws-with-up-to-200-in-credits/)
new customers on the *free plan* get $100 in credits at sign-up and up to $100 more for trying services. The plan ends after six
months or when credits run out, and the account then closes instead of charging you. Choose the **free plan**, not the paid one.
It leaves out some services; if `terraform apply` says one is not allowed, that is why.

1. Create the account and [install Terraform](https://developer.hashicorp.com/terraform/install) and the
   [AWS CLI](https://docs.aws.amazon.com/cli/latest/userguide/getting-started-install.html). Sign in with `aws login` or `aws configure`.
2. Store the email password:

   ```sh
   aws ssm put-parameter --name /ichnion/smtp-password --type SecureString --value "the app password"
   ```

3. Deploy. Read the plan before you type `yes`.

   ```sh
   cd infrastructure/terraform/environments/single
   cp terraform.tfvars.example terraform.tfvars        # fill it in
   terraform init
   terraform apply
   ```

4. Wait about five minutes and open the `site` address it prints. Register with your `admin_email` to become the administrator.

To look around inside: `aws ssm start-session --target INSTANCE_ID`, then `sudo tail -f /var/log/cloud-init-output.log`.

**When you are done, run `terraform destroy`.** It deletes everything, including the database.

| Monthly use of credits | |
|---|---|
| EC2 `t4g.small`, $0.0168 an hour | $12.3 |
| Public address, $0.005 an hour | $3.7 |
| Disk, 20 GB | $1.6 |
| SQS, S3, Lambda, logs, alarms | about $1 |

The EC2 and disk prices were not read from the price list; check them on the AWS calculator.

### The full version, for a day

`environments/dev` is the design in [ARCHITECTURE.md](ARCHITECTURE.md): ECS Fargate, RDS, a load balancer and private networking. It uses
about $2 of credits a day. Follow [DEPLOYMENT.md](DEPLOYMENT.md), take your screenshots, and destroy it the same day.

## Option B: any Linux machine

A free virtual machine from another provider, or a spare computer at home whose ports 80 and 443 are reachable. Oracle Cloud has an
Always Free tier, but people reported in 2026 that its limits were cut and that capacity is often missing, so do not count on it.

```sh
git clone https://github.com/ManishAdithya/Ichnion.git && cd Ichnion
./scripts/server-setup.sh
```

It asks for your email details, gets an HTTPS certificate by itself, and uses a free `sslip.io` address if you have no domain.

| To | Run, in the `Ichnion` folder |
|---|---|
| Update | `git pull`, then the setup script again |
| See logs | `docker compose -f compose.server.yml --env-file .env.server logs -f` |
| Stop | `docker compose -f compose.server.yml --env-file .env.server down` |

## Backups

The database is saved to `backups/` every day, and the newest seven are kept. Option B saves the page versions beside it. On AWS,
versions are in S3 already and the database backups are copied there. To restore on a new machine, with nothing running:

```sh
D="docker compose -f compose.server.yml --env-file .env.server"
$D up -d --wait postgres
$D exec -T postgres pg_restore -U ichnion -d ichnion --clean --if-exists < backups/ichnion-DATE.dump
$D run --rm -T --no-deps --user 0 --entrypoint sh worker -c 'tar -xzf - -C /data' < backups/snapshots-DATE.tar.gz   # option B only
$D up -d
```

## What has been tested

On 20 December 2026 the single-machine setup ran on Docker Desktop: HTTPS, sign-up with email over SMTP, a monitor on a live page, a full
restart, and a restore after deleting all data. The AWS version has only been run against Terraform's simulated AWS, not a real account.
