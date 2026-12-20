# Costs

Monthly estimates for `us-east-1` at 730 hours. Unit prices were read from AWS's public price list on 20 December 2026, except
NAT gateway and EC2, which are marked. **Nothing here has been deployed or billed.** Check prices for your region and account
before applying. Do not assume the free tier covers this: it depends on the age and type of your account.

| Item | Unit price | `dev` | `prod` |
|---|---|---|---|
| Web task, 0.25 vCPU and 1 GB, ARM | $0.03238/vCPU-h, $0.00356/GB-h | 1: $8.5 | 2: $17.0 |
| Worker, ARM | the same; Spot is usually well below | 0.25 vCPU, 1 GB, Spot: up to $8.5 | 1 vCPU, 2 GB: $28.8 |
| Load balancer, about 0.1 capacity unit | $0.0225/h, $0.008/LCU-h | $17.0 | $17.5 |
| Public IPv4 addresses | $0.005/h each | 4: $14.6 | 5: $18.3 |
| RDS PostgreSQL | micro $0.016/h; small Multi-AZ $0.065/h | $11.7 | $47.5 |
| Database storage, 20 GB | $0.115, or $0.23 Multi-AZ, per GB | $2.3 | $4.6 |
| Logs, secret, alarms, SQS, S3, ECR, SES | see below | about $2.5 | about $6.5 |
| **Total** | | **about $65** | **about $140** |

Assumptions: up to 1,000 monitors; 1 GB (dev) or 5 GB (prod) of logs; 1 to 5 GB of snapshots; 10,000 emails in prod at $0.10 per
thousand; little traffic. Taxes, support plans, data transfer and a domain are not included.

## What drives the bill

Fixed costs dominate. Load balancer, addresses and database are over two thirds of `dev`. Checks themselves are cheap: an
unchanged page writes nothing to S3 and uses about four SQS requests, so 1,000 hourly monitors (720,000 checks) add about $1.20
of SQS.

## Trade-offs

**Fargate or EC2.** One `t4g.small` (about $12, price not re-checked) could run everything, including the database. You would
then patch the host, lose per-task IAM roles and network isolation for the component that fetches untrusted pages, and have a
single point of failure. Fargate costs more and removes that work.

**RDS or something smaller.** PostgreSQL in a container saves about $14 in `dev` and gives up managed backups and recovery.
Serverless databases that pause are cheap when idle, but the scheduler's five-minute tick would keep one awake.

**Always-on or scheduled workers.** Starting a worker only for each tick would save a few dollars on Spot and make every preview
wait a minute or more for a task to start. The worker stays on, with autoscaling above it.

**NAT gateway or public addresses.** By default tasks have public IPs and accept no inbound traffic from the internet, because
their security groups allow none. NAT gateways (about $0.045/h each, price not re-checked) hide the addresses and give a fixed
outbound IP. In `prod`, two of them add about $62 plus $0.045 per GB. Set `use_nat_gateway = true` if policy demands it.

**How often to check.** Hourly instead of daily means 24 times the fetches but, for pages that rarely change, almost no extra
storage. The real limits are worker time and politeness to the sites.

## Keeping it under control

- Quotas: 25 monitors, 10 manual checks and 30 previews per hour per account. One hour is the shortest interval.
- Concurrency: 4 jobs per queue per worker, at most 1 (dev) or 4 (prod) workers, and one browser at a time.
- Storage: the owner's retention setting, removed continuously. Logs expire after 7 or 30 days. ECR keeps 10 images.
- An AWS budget emails `alert_email` when the forecast passes 80% of `monthly_budget_usd`. It warns; it does not stop anything.
- `terraform destroy` removes `dev` completely. See [DEPLOYMENT.md](DEPLOYMENT.md#removing-everything).
