locals {
  worker_size = var.render_enabled ? { cpu = 1024, memory = 2048 } : { cpu = 256, memory = 1024 }

  environment = {
    SPRING_PROFILES_ACTIVE        = "prod"
    DB_HOST                       = aws_db_instance.main.address
    DB_PARAMS                     = "?sslmode=require"
    AWS_REGION                    = data.aws_region.current.region
    ICHNION_BASE_URL              = var.base_url
    ICHNION_SNAPSHOT_BUCKET       = module.pipeline.bucket.id
    ICHNION_JOBS_QUEUE_URL        = module.pipeline.queues["jobs"].id
    ICHNION_INTERACTIVE_QUEUE_URL = module.pipeline.queues["interactive"].id
    ICHNION_EVENTS_QUEUE_URL      = module.pipeline.queues["events"].id
    ICHNION_EMAIL_FROM            = "Ichnion <no-reply@${var.email_domain}>"
    ICHNION_ADMIN_EMAILS          = join(",", var.admin_emails)
    ICHNION_RENDER_ENABLED        = tostring(var.render_enabled)
    ICHNION_MONITORS_PER_USER     = tostring(var.monitors_per_user)
  }
  environment_list = [for k, v in local.environment : { name = k, value = v }]
  secrets          = [{ name = "DB_PASSWORD", valueFrom = aws_secretsmanager_secret.db.arn }]
  log_options = { for name in ["web", "worker"] : name => {
    logDriver = "awslogs"
    options = {
      awslogs-group         = aws_cloudwatch_log_group.service[name].name
      awslogs-region        = data.aws_region.current.region
      awslogs-stream-prefix = name
    }
  } }
}

resource "aws_ecs_cluster" "main" {
  name = var.name
  setting {
    name  = "containerInsights"
    value = "disabled" # Charged per metric. The free ECS, SQS and load balancer metrics cover the alarms.
  }
}

resource "aws_ecs_cluster_capacity_providers" "main" {
  cluster_name       = aws_ecs_cluster.main.name
  capacity_providers = ["FARGATE", "FARGATE_SPOT"]
}

resource "aws_cloudwatch_log_group" "service" {
  for_each          = toset(["web", "worker"])
  name              = "/ecs/${var.name}/${each.key}"
  retention_in_days = var.log_retention_days
}

# nginx and the API share a task: one thing to pay for, one target group, and the API has no open port of its own.
resource "aws_ecs_task_definition" "web" {
  family                   = "${var.name}-web"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 1024
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.web.arn
  runtime_platform {
    cpu_architecture        = "ARM64"
    operating_system_family = "LINUX"
  }
  container_definitions = jsonencode([
    {
      name             = "frontend"
      image            = "${var.image_registry}-frontend:${var.image_tag}"
      essential        = true
      portMappings     = [{ containerPort = 8080 }]
      environment      = [{ name = "API_UPSTREAM", value = "127.0.0.1:8081" }]
      dependsOn        = [{ containerName = "api", condition = "HEALTHY" }]
      logConfiguration = local.log_options["web"]
    },
    {
      name        = "api"
      image       = "${var.image_registry}-api:${var.image_tag}"
      essential   = true
      environment = concat(local.environment_list, [{ name = "PORT", value = "8081" }, { name = "DB_POOL_SIZE", value = "10" }])
      secrets     = local.secrets
      stopTimeout = 60
      healthCheck = {
        command     = ["CMD", "healthcheck"]
        interval    = 15
        timeout     = 5
        retries     = 4
        startPeriod = 120
      }
      logConfiguration = local.log_options["web"]
    },
  ])
}

resource "aws_ecs_service" "web" {
  name                               = "web"
  cluster                            = aws_ecs_cluster.main.id
  task_definition                    = aws_ecs_task_definition.web.arn
  desired_count                      = var.web_count
  launch_type                        = "FARGATE"
  health_check_grace_period_seconds  = 180
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }
  network_configuration {
    subnets          = aws_subnet.app[*].id
    security_groups  = [aws_security_group.web.id]
    assign_public_ip = !var.use_nat_gateway
  }
  load_balancer {
    target_group_arn = aws_lb_target_group.web.arn
    container_name   = "frontend"
    container_port   = 8080
  }
  depends_on = [aws_lb_listener.http, aws_iam_role_policy_attachment.execution, aws_iam_role_policy.execution_secret]
}

resource "aws_ecs_task_definition" "worker" {
  family                   = "${var.name}-worker"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = local.worker_size.cpu
  memory                   = local.worker_size.memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.worker.arn
  runtime_platform {
    cpu_architecture        = "ARM64"
    operating_system_family = "LINUX"
  }
  container_definitions = jsonencode([{
    name            = "worker"
    image           = "${var.image_registry}-worker:${var.image_tag}"
    essential       = true
    environment     = local.environment_list
    secrets         = local.secrets
    stopTimeout     = 110 # Lets running checks finish. Fargate allows 120 at most.
    linuxParameters = { initProcessEnabled = true }
    healthCheck = {
      command     = ["CMD", "healthcheck"]
      interval    = 30
      timeout     = 5
      retries     = 4
      startPeriod = 120
    }
    logConfiguration = local.log_options["worker"]
  }])
}

resource "aws_ecs_service" "worker" {
  name                               = "worker"
  cluster                            = aws_ecs_cluster.main.id
  task_definition                    = aws_ecs_task_definition.worker.arn
  desired_count                      = var.worker_min_count
  deployment_minimum_healthy_percent = 0 # Jobs wait in SQS during a deployment.
  deployment_maximum_percent         = 200
  capacity_provider_strategy {
    capacity_provider = var.worker_use_spot ? "FARGATE_SPOT" : "FARGATE"
    weight            = 1
  }
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }
  network_configuration {
    subnets          = aws_subnet.app[*].id
    security_groups  = [aws_security_group.worker.id]
    assign_public_ip = !var.use_nat_gateway
  }
  lifecycle { ignore_changes = [desired_count] }
  depends_on = [aws_ecs_cluster_capacity_providers.main, aws_iam_role_policy_attachment.execution, aws_iam_role_policy.execution_secret]
}

resource "aws_appautoscaling_target" "worker" {
  service_namespace  = "ecs"
  resource_id        = "service/${aws_ecs_cluster.main.name}/${aws_ecs_service.worker.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  min_capacity       = var.worker_min_count
  max_capacity       = var.worker_max_count
}

resource "aws_appautoscaling_policy" "worker" {
  name               = "backlog"
  policy_type        = "TargetTrackingScaling"
  service_namespace  = aws_appautoscaling_target.worker.service_namespace
  resource_id        = aws_appautoscaling_target.worker.resource_id
  scalable_dimension = aws_appautoscaling_target.worker.scalable_dimension
  target_tracking_scaling_policy_configuration {
    target_value       = 50
    scale_out_cooldown = 120
    scale_in_cooldown  = 600
    customized_metric_specification {
      namespace   = "AWS/SQS"
      metric_name = "ApproximateNumberOfMessagesVisible"
      statistic   = "Average"
      dimensions {
        name  = "QueueName"
        value = module.pipeline.queues["jobs"].name
      }
    }
  }
}

resource "aws_lb" "main" {
  name                       = var.name
  load_balancer_type         = "application"
  security_groups            = [aws_security_group.alb.id]
  subnets                    = aws_subnet.public[*].id
  drop_invalid_header_fields = true
  enable_deletion_protection = var.protect_data
}

resource "aws_lb_target_group" "web" {
  name_prefix          = "web-"
  port                 = 8080
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = aws_vpc.main.id
  deregistration_delay = 30
  health_check {
    path                = "/healthz"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
  lifecycle { create_before_destroy = true }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.main.arn
  port              = 80
  protocol          = "HTTP"
  default_action {
    type             = var.certificate_arn == null ? "forward" : "redirect"
    target_group_arn = var.certificate_arn == null ? aws_lb_target_group.web.arn : null
    dynamic "redirect" {
      for_each = var.certificate_arn == null ? [] : [1]
      content {
        port        = "443"
        protocol    = "HTTPS"
        status_code = "HTTP_301"
      }
    }
  }
}

resource "aws_lb_listener" "https" {
  count             = var.certificate_arn == null ? 0 : 1
  load_balancer_arn = aws_lb.main.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.certificate_arn
  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.web.arn
  }
}
